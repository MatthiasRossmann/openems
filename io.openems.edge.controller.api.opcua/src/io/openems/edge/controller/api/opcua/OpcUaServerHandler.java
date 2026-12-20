package io.openems.edge.controller.api.opcua;

import java.io.File;
import java.security.Security;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.eclipse.milo.opcua.sdk.server.OpcUaServer;
import org.eclipse.milo.opcua.sdk.server.api.config.OpcUaServerConfig;
import org.eclipse.milo.opcua.sdk.server.api.config.OpcUaServerConfigBuilder;
import org.eclipse.milo.opcua.stack.core.security.DefaultCertificateManager;
import org.eclipse.milo.opcua.stack.core.security.SecurityPolicy;
import org.eclipse.milo.opcua.stack.core.types.builtin.LocalizedText;
import org.eclipse.milo.opcua.stack.core.types.enumerated.MessageSecurityMode;
import org.eclipse.milo.opcua.stack.core.types.enumerated.UserTokenType;
import org.eclipse.milo.opcua.stack.core.types.structured.UserTokenPolicy;
import org.eclipse.milo.opcua.stack.server.EndpointConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.openems.common.session.Role;
import io.openems.edge.common.component.ComponentManager;
import io.openems.edge.common.user.UserService;
import io.openems.edge.controller.api.common.ApiWorker;

public class OpcUaServerHandler {

	static {
		if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
			Security.addProvider(new BouncyCastleProvider());
		}
	}

	private final Logger log = LoggerFactory.getLogger(OpcUaServerHandler.class);
	private final ComponentManager componentManager;
	private final UserService userService;
	private final ApiWorker apiWorker;
	private final File securityDir;
	private final int port;
	private final String hostname;
	private final boolean allowUnencryptedEndpoint;
	private final String keystorePassword;
	private final Role minReadRole;
	private final Role minWriteRole;
	private OpcUaServer server;
	private OpenEmsNamespace namespace;

	public OpcUaServerHandler(ComponentManager componentManager, UserService userService, ApiWorker apiWorker,
			File securityDir, int port, String hostname, boolean allowUnencryptedEndpoint, String keystorePassword,
			Role minReadRole, Role minWriteRole) {
		this.componentManager = componentManager;
		this.userService = userService;
		this.apiWorker = apiWorker;
		this.securityDir = securityDir;
		this.port = port;
		this.hostname = (hostname == null || hostname.isBlank()) ? "localhost" : hostname.trim();
		this.allowUnencryptedEndpoint = allowUnencryptedEndpoint;
		this.keystorePassword = keystorePassword;
		this.minReadRole = minReadRole;
		this.minWriteRole = minWriteRole;
	}

	/**
	 * Starts the OPC-UA server.
	 *
	 * @return a {@link CompletableFuture} that completes when the server is started
	 */
	public CompletableFuture<OpcUaServer> startup() {
		try {
			this.log.info("Building OPC-UA server config...");
			OpcUaServerConfig config = this.buildConfig();
			this.server = new OpcUaServer(config);

			this.log.info("Creating OpenEMS namespace...");
			this.namespace = new OpenEmsNamespace(this.server, this.componentManager, this.apiWorker, this.minReadRole,
					this.minWriteRole);

			// Start the server before namespace lifecycle registration
			this.server.startup().get();

			// ManagedNamespaceWithLifecycle#startup registers the namespace automatically
			this.log.info("Starting namespace lifecycle...");
			this.namespace.startup();

			this.log.info("Initializing namespace...");
			this.namespace.initialize();
			this.log.info("Namespace initialized");

			return CompletableFuture.completedFuture(this.server);
		} catch (Exception e) {
			CompletableFuture<OpcUaServer> failed = new CompletableFuture<>();
			failed.completeExceptionally(e);
			return failed;
		}
	}

	/**
	 * Synchronize the OPC-UA namespace with current OpenEMS components and
	 * channels. Called on CONFIG_UPDATE and CHANNEL_UPDATE events.
	 */
	public void synchronizeNamespace() {
		if (this.namespace != null) {
			this.namespace.synchronize();
		}
	}

	/**
	 * Shuts down the OPC-UA server.
	 */
	public void shutdown() {
		if (this.namespace != null) {
			try {
				this.namespace.shutdown();
			} catch (Exception e) {
				this.log.warn("Error during OPC-UA namespace shutdown", e);
			}
		}
		if (this.server != null) {
			try {
				this.server.shutdown().get();
			} catch (Exception e) {
				this.log.warn("Error during OPC-UA server shutdown", e);
			}
		}
	}

	OpcUaServer getServer() {
		return this.server;
	}

	OpenEmsNamespace getNamespace() {
		return this.namespace;
	}

	private OpcUaServerConfig buildConfig() throws Exception {
		KeyStoreLoader loader = new KeyStoreLoader().load(this.securityDir, this.keystorePassword, this.hostname);

		DefaultCertificateManager certificateManager = new DefaultCertificateManager(//
				loader.getServerKeyPair(), //
				loader.getServerCertificate());

		OpcUaServerConfigBuilder builder = new OpcUaServerConfigBuilder();
		builder.setApplicationUri("urn:openems:opcua:server");
		builder.setApplicationName(LocalizedText.english("OpenEMS OPC UA Server"));
		builder.setCertificateManager(certificateManager);
		builder.setIdentityValidator(new OpenEmsIdentityValidator(this.userService));

		Set<EndpointConfiguration> endpointConfigurations = new HashSet<>();
		UserTokenPolicy usernamePolicy = new UserTokenPolicy(//
				"username_policy", //
				UserTokenType.UserName, //
				null, //
				null, //
				null);

		EnumSet<SecurityPolicy> policies = EnumSet.of(SecurityPolicy.Basic256Sha256);
		if (this.allowUnencryptedEndpoint) {
			this.log.warn("OPC UA unencrypted endpoint (SecurityPolicy.None) is enabled. Do not use in production.");
			policies.add(SecurityPolicy.None);
		}

		for (SecurityPolicy securityPolicy : policies) {
			EndpointConfiguration.Builder endpointBuilder = EndpointConfiguration.newBuilder() //
					.setBindAddress("0.0.0.0") //
					.setHostname(this.hostname) //
					.setBindPort(this.port) //
					.setSecurityPolicy(securityPolicy) //
					.addTokenPolicy(usernamePolicy);

			if (securityPolicy == SecurityPolicy.None) {
				endpointBuilder.setSecurityMode(MessageSecurityMode.None);
			} else {
				endpointBuilder.setSecurityMode(MessageSecurityMode.SignAndEncrypt);
				endpointBuilder.setCertificate(loader.getServerCertificate());
			}

			endpointConfigurations.add(endpointBuilder.build());
		}

		builder.setEndpoints(endpointConfigurations);

		return builder.build();
	}
}
