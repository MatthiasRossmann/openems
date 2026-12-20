package io.openems.edge.controller.api.opcua;

import java.io.File;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.osgi.service.component.ComponentContext;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.ConfigurationPolicy;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.event.Event;
import org.osgi.service.event.EventHandler;
import org.osgi.service.event.propertytypes.EventTopics;
import org.osgi.service.metatype.annotations.Designate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.common.util.concurrent.ThreadFactoryBuilder;

import io.openems.common.exceptions.OpenemsError.OpenemsNamedException;
import io.openems.common.utils.ThreadPoolUtils;
import io.openems.edge.common.channel.ChannelUtils;
import io.openems.edge.common.component.AbstractOpenemsComponent;
import io.openems.edge.common.component.ComponentManager;
import io.openems.edge.common.component.OpenemsComponent;
import io.openems.edge.common.event.EdgeEventConstants;
import io.openems.edge.common.user.UserService;
import io.openems.edge.controller.api.Controller;
import io.openems.edge.controller.api.common.ApiWorker;

@Designate(ocd = Config.class, factory = true)
@Component(//
		name = "Controller.Api.OpcUa", //
		immediate = true, //
		configurationPolicy = ConfigurationPolicy.REQUIRE //
)
@EventTopics({ //
		EdgeEventConstants.TOPIC_CONFIG_UPDATE, //
		EdgeEventConstants.TOPIC_CHANNEL_UPDATE //
})
public class OpcUaApiImpl extends AbstractOpenemsComponent
		implements OpcUaApi, Controller, OpenemsComponent, EventHandler {

	private final Logger log = LoggerFactory.getLogger(OpcUaApiImpl.class);

	protected final ApiWorker apiWorker = new ApiWorker(this);

	@Reference
	private ComponentManager componentManager;

	@Reference
	private UserService userService;

	private final ScheduledExecutorService syncScheduler = Executors.newSingleThreadScheduledExecutor(//
			new ThreadFactoryBuilder().setNameFormat("OpcUaSync-%d").setDaemon(true).build());
	private final AtomicBoolean syncRequested = new AtomicBoolean(false);
	private final File securityDirOverride;
	private OpcUaServerHandler serverHandler;

	public OpcUaApiImpl() {
		this(null);
	}

	OpcUaApiImpl(File securityDirOverride) {
		super(OpenemsComponent.ChannelId.values(), //
				Controller.ChannelId.values(), //
				OpcUaApi.ChannelId.values());
		this.securityDirOverride = securityDirOverride;
		this.apiWorker.setLogChannel(this.getApiWorkerLogChannel());
	}

	@Activate
	void activate(ComponentContext context, Config config) {
		super.activate(context, config.id(), config.alias(), config.enabled());
		if (!this.isEnabled()) {
			return;
		}

		this.apiWorker.setTimeoutSeconds(config.apiTimeout());

		File securityDir = this.resolveSecurityDir();

		try {
			this.serverHandler = new OpcUaServerHandler(this.componentManager, this.userService, this.apiWorker,
					securityDir, config.port(), config.hostname(), config.allowUnencryptedEndpoint(),
					config.keystorePassword(), config.minReadRole(), config.minWriteRole());
			this.serverHandler.startup().get();
			ChannelUtils.setValue(this, OpcUaApi.ChannelId.UNABLE_TO_START, false);
			this.logInfo(this.log, "OPC-UA Server started successfully on port " + config.port());

			// Defer initial namespace sync to avoid OSGi service cycle during activation
			this.requestSync();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			ChannelUtils.setValue(this, OpcUaApi.ChannelId.UNABLE_TO_START, true);
			this.logError(this.log, "Unable to start OPC UA Server on port [" + config.port() + "]: " + e.getMessage());
		} catch (ExecutionException e) {
			ChannelUtils.setValue(this, OpcUaApi.ChannelId.UNABLE_TO_START, true);
			this.logError(this.log, "Unable to start OPC UA Server on port [" + config.port() + "]: " + e.getMessage());
		}
	}

	@Override
	@Deactivate
	protected void deactivate() {
		ThreadPoolUtils.shutdownAndAwaitTermination(this.syncScheduler, 5);
		if (this.serverHandler != null) {
			this.serverHandler.shutdown();
			this.serverHandler = null;
		}
		super.deactivate();
	}

	@Override
	public void run() throws OpenemsNamedException {
		this.apiWorker.run();
	}

	@Override
	public void handleEvent(Event event) {
		if (!this.isEnabled()) {
			return;
		}
		switch (event.getTopic()) {
		case EdgeEventConstants.TOPIC_CONFIG_UPDATE, EdgeEventConstants.TOPIC_CHANNEL_UPDATE -> {
			this.log.debug("Received event [{}], scheduling OPC-UA namespace sync", event.getTopic());
			this.requestSync();
		}
		default -> {
			// ignore unrelated events
		}
		}
	}

	OpcUaServerHandler getServerHandler() {
		return this.serverHandler;
	}

	private File resolveSecurityDir() {
		if (this.securityDirOverride != null) {
			return this.securityDirOverride;
		}
		String configDir = System.getProperty("felix.cm.dir");
		if (configDir != null) {
			return new File(configDir, "opcua-security");
		}
		return new File("security");
	}

	/**
	 * Coalescing sync: the first event in a burst triggers a sync after 2 seconds.
	 * Subsequent events during those 2 seconds are coalesced. A follow-up sync runs
	 * 5 seconds later to catch components still being activated by OSGi SCR.
	 */
	private void requestSync() {
		if (this.syncRequested.compareAndSet(false, true)) {
			try {
				this.syncScheduler.schedule(() -> {
					this.syncRequested.set(false);
					var handler = this.serverHandler;
					if (handler != null) {
						handler.synchronizeNamespace();
						try {
							this.syncScheduler.schedule(() -> {
								var followUpHandler = this.serverHandler;
								if (followUpHandler != null) {
									followUpHandler.synchronizeNamespace();
								}
							}, 5, TimeUnit.SECONDS);
						} catch (RejectedExecutionException e) {
							this.log.debug("Skipping follow-up OPC-UA namespace sync during shutdown");
						}
					}
				}, 2, TimeUnit.SECONDS);
			} catch (RejectedExecutionException e) {
				this.syncRequested.set(false);
				this.log.debug("Skipping OPC-UA namespace sync during shutdown");
			}
		}
	}
}
