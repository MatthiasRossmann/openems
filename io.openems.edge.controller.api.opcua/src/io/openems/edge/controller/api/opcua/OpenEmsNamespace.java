package io.openems.edge.controller.api.opcua;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import org.eclipse.milo.opcua.sdk.core.AccessLevel;
import org.eclipse.milo.opcua.sdk.core.Reference;
import org.eclipse.milo.opcua.sdk.core.nodes.VariableNode;
import org.eclipse.milo.opcua.sdk.server.OpcUaServer;
import org.eclipse.milo.opcua.sdk.server.Session;
import org.eclipse.milo.opcua.sdk.server.api.DataItem;
import org.eclipse.milo.opcua.sdk.server.api.ManagedNamespaceWithLifecycle;
import org.eclipse.milo.opcua.sdk.server.api.MonitoredItem;
import org.eclipse.milo.opcua.sdk.server.nodes.AttributeContext;
import org.eclipse.milo.opcua.sdk.server.nodes.UaFolderNode;
import org.eclipse.milo.opcua.sdk.server.nodes.UaVariableNode;
import org.eclipse.milo.opcua.sdk.server.nodes.delegates.AttributeDelegate;
import org.eclipse.milo.opcua.sdk.server.util.SubscriptionModel;
import org.eclipse.milo.opcua.stack.core.Identifiers;
import org.eclipse.milo.opcua.stack.core.StatusCodes;
import org.eclipse.milo.opcua.stack.core.UaException;
import org.eclipse.milo.opcua.stack.core.types.builtin.DataValue;
import org.eclipse.milo.opcua.stack.core.types.builtin.LocalizedText;
import org.eclipse.milo.opcua.stack.core.types.builtin.NodeId;
import org.eclipse.milo.opcua.stack.core.types.builtin.StatusCode;
import org.eclipse.milo.opcua.stack.core.types.builtin.Variant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.openems.common.session.Role;
import io.openems.edge.common.channel.Channel;
import io.openems.edge.common.channel.WriteChannel;
import io.openems.edge.common.component.ComponentManager;
import io.openems.edge.common.component.OpenemsComponent;
import io.openems.edge.common.type.TypeUtils;
import io.openems.edge.common.user.User;
import io.openems.edge.controller.api.common.ApiWorker;
import io.openems.edge.controller.api.common.WritePojo;

public class OpenEmsNamespace extends ManagedNamespaceWithLifecycle {

	private static final Logger LOG = LoggerFactory.getLogger(OpenEmsNamespace.class);

	private final ComponentManager componentManager;
	private final ApiWorker apiWorker;
	private final SubscriptionModel subscriptionModel;
	private final Role minReadRole;
	private final Role minWriteRole;
	private volatile UaFolderNode openEmsFolder;

	/** Maps componentId to its folder node. */
	private final Map<String, UaFolderNode> componentNodes = new ConcurrentHashMap<>();
	/** Maps componentId/channelId to its variable node. */
	private final Map<String, UaVariableNode> channelNodes = new ConcurrentHashMap<>();

	public OpenEmsNamespace(OpcUaServer server, ComponentManager componentManager, ApiWorker apiWorker,
			Role minReadRole, Role minWriteRole) {
		super(server, "urn:openems:opcua:server");
		this.componentManager = componentManager;
		this.apiWorker = apiWorker;
		this.minReadRole = minReadRole;
		this.minWriteRole = minWriteRole;
		this.subscriptionModel = new SubscriptionModel(server, this);

		this.getLifecycleManager().addShutdownTask(this::onShutdown);
	}

	/**
	 * Initialize the namespace by creating the OpenEMS folder structure and
	 * starting the subscription model. This method must be called once after the
	 * OPC-UA server is fully started. Component synchronization is deferred to
	 * avoid OSGi service cycles during activation.
	 */
	public void initialize() {
		if (this.openEmsFolder != null) {
			LOG.warn("OpenEMS namespace already initialized");
			return;
		}
		LOG.info("Initializing OpenEMS namespace...");

		this.subscriptionModel.startup();

		NodeId folderId = this.newNodeId("OpenEMS");
		this.openEmsFolder = new UaFolderNode(this.getNodeContext(), folderId, this.newQualifiedName("OpenEMS"),
				LocalizedText.english("OpenEMS"));

		this.getNodeManager().addNode(this.openEmsFolder);

		// Link OpenEMS folder under Objects folder
		this.openEmsFolder.addReference(new Reference(//
				folderId, //
				Identifiers.Organizes, //
				Identifiers.ObjectsFolder.expanded(), //
				false // inverse: ObjectsFolder --Organizes--> OpenEMS
		));

		LOG.info("OpenEMS namespace folder created");
	}

	/**
	 * Synchronize the OPC-UA namespace with current OpenEMS enabled components and
	 * their channels. Adds new components/channels and removes disabled or deleted
	 * ones.
	 */
	public synchronized void synchronize() {
		if (this.openEmsFolder == null) {
			LOG.warn("synchronize called but OpenEMS folder is null");
			return;
		}

		var enabledComponents = this.componentManager.getEnabledComponents();
		var enabledComponentIds = enabledComponents.stream() //
				.map(OpenemsComponent::id) //
				.collect(Collectors.toSet());

		// Remove components that are no longer enabled
		var componentsToRemove = new HashSet<>(this.componentNodes.keySet());
		componentsToRemove.removeAll(enabledComponentIds);
		for (String componentId : componentsToRemove) {
			this.removeComponent(componentId);
		}

		// Add new components and synchronize channels for existing ones
		for (OpenemsComponent component : enabledComponents) {
			String componentId = component.id();
			if (!this.componentNodes.containsKey(componentId)) {
				this.addComponent(this.openEmsFolder, component);
				LOG.debug("Added component: {}", componentId);
			} else {
				this.synchronizeChannels(component);
			}
		}

		LOG.debug("Synchronized namespace: {} components", this.componentNodes.size());
	}

	UaVariableNode getChannelNode(String channelAddress) {
		return this.channelNodes.get(channelAddress);
	}

	private void synchronizeChannels(OpenemsComponent component) {
		String componentId = component.id();
		UaFolderNode componentNode = this.componentNodes.get(componentId);
		if (componentNode == null) {
			return;
		}

		Set<String> currentChannelIds = component.channels().stream() //
				.map(ch -> componentId + "/" + ch.channelId().id()) //
				.collect(Collectors.toSet());

		Set<String> channelsToRemove = this.channelNodes.keySet().stream() //
				.filter(key -> key.startsWith(componentId + "/")) //
				.filter(key -> !currentChannelIds.contains(key)) //
				.collect(Collectors.toSet());

		for (String channelKey : channelsToRemove) {
			this.removeChannel(channelKey);
		}

		for (Channel<?> channel : component.channels()) {
			String channelKey = componentId + "/" + channel.channelId().id();
			if (!this.channelNodes.containsKey(channelKey)) {
				this.addChannel(componentNode, component, channel);
				LOG.debug("Added channel: {}", channelKey);
			}
		}
	}

	private void removeComponent(String componentId) {
		UaFolderNode componentNode = this.componentNodes.remove(componentId);
		if (componentNode == null) {
			return;
		}

		var channelKeysToRemove = this.channelNodes.keySet().stream() //
				.filter(key -> key.startsWith(componentId + "/")) //
				.collect(Collectors.toSet());

		for (String channelKey : channelKeysToRemove) {
			UaVariableNode channelNode = this.channelNodes.remove(channelKey);
			if (channelNode != null) {
				this.getNodeManager().removeNode(channelNode.getNodeId());
			}
		}

		this.getNodeManager().removeNode(componentNode.getNodeId());
		LOG.debug("Removed component: {}", componentId);
	}

	private void removeChannel(String channelKey) {
		UaVariableNode channelNode = this.channelNodes.remove(channelKey);
		if (channelNode != null) {
			this.getNodeManager().removeNode(channelNode.getNodeId());
			LOG.debug("Removed channel: {}", channelKey);
		}
	}

	private void onShutdown() {
		this.subscriptionModel.shutdown();
		this.channelNodes.clear();
		this.componentNodes.clear();
		LOG.info("OpenEmsNamespace shutdown complete");
	}

	@Override
	public void onDataItemsCreated(List<DataItem> dataItems) {
		try {
			this.subscriptionModel.onDataItemsCreated(dataItems);
		} catch (Exception e) {
			LOG.warn("Error in onDataItemsCreated", e);
		}
	}

	@Override
	public void onDataItemsModified(List<DataItem> dataItems) {
		try {
			this.subscriptionModel.onDataItemsModified(dataItems);
		} catch (Exception e) {
			LOG.warn("Error in onDataItemsModified", e);
		}
	}

	@Override
	public void onDataItemsDeleted(List<DataItem> dataItems) {
		try {
			this.subscriptionModel.onDataItemsDeleted(dataItems);
		} catch (Exception e) {
			LOG.warn("Error in onDataItemsDeleted", e);
		}
	}

	@Override
	public void onMonitoringModeChanged(List<MonitoredItem> monitoredItems) {
		try {
			this.subscriptionModel.onMonitoringModeChanged(monitoredItems);
		} catch (Exception e) {
			LOG.warn("Error in onMonitoringModeChanged", e);
		}
	}

	private void addComponent(UaFolderNode parent, OpenemsComponent component) {
		String componentId = component.id();
		NodeId componentNodeId = this.newNodeId(componentId);

		UaFolderNode componentNode = new UaFolderNode(this.getNodeContext(), componentNodeId,
				this.newQualifiedName(componentId), LocalizedText.english(componentId));

		this.getNodeManager().addNode(componentNode);
		parent.addOrganizes(componentNode);
		this.componentNodes.put(componentId, componentNode);

		for (Channel<?> channel : component.channels()) {
			this.addChannel(componentNode, component, channel);
		}
	}

	private void addChannel(UaFolderNode parent, OpenemsComponent component, Channel<?> channel) {
		String name = channel.channelId().id();
		String componentId = component.id();
		String channelKey = componentId + "/" + name;
		NodeId nodeId = this.newNodeId(channelKey);

		UaVariableNode node = new UaVariableNode.UaVariableNodeBuilder(this.getNodeContext()) //
				.setNodeId(nodeId) //
				.setBrowseName(this.newQualifiedName(name)) //
				.setDisplayName(LocalizedText.english(name)) //
				.setDescription(LocalizedText.english(channel.channelId().doc().getText())) //
				.build();

		Set<AccessLevel> accessLevels;
		if (channel instanceof WriteChannel) {
			accessLevels = Set.of(AccessLevel.CurrentRead, AccessLevel.CurrentWrite);
		} else {
			accessLevels = Set.of(AccessLevel.CurrentRead);
		}
		node.setAccessLevel(AccessLevel.toValue(accessLevels));
		node.setUserAccessLevel(AccessLevel.toValue(accessLevels));

		// Use dynamic lookup so the delegate survives component re-activation
		node.setAttributeDelegate(new ChannelAttributeDelegate(componentId, name));

		this.getNodeManager().addNode(node);
		parent.addOrganizes(node);
		this.channelNodes.put(channelKey, node);
	}

	/**
	 * Dynamically resolves a {@link Channel} by component ID and channel name via
	 * the {@link ComponentManager}. This avoids holding stale references when
	 * components are re-activated at runtime.
	 */
	private class ChannelAttributeDelegate implements AttributeDelegate {
		private final String componentId;
		private final String channelName;

		ChannelAttributeDelegate(String componentId, String channelName) {
			this.componentId = componentId;
			this.channelName = channelName;
		}

		/**
		 * Looks up the current live channel from the ComponentManager.
		 *
		 * @return the live {@link Channel}
		 * @throws UaException if the component or channel is unavailable
		 */
		private Channel<?> resolveChannel() throws UaException {
			try {
				var component = OpenEmsNamespace.this.componentManager.getComponent(this.componentId);
				return component.channel(this.channelName);
			} catch (Exception e) {
				throw new UaException(StatusCodes.Bad_NodeIdUnknown,
						"Channel " + this.componentId + "/" + this.channelName + " not available");
			}
		}

		@Override
		public DataValue getValue(AttributeContext context, VariableNode node) throws UaException {
			this.requireRole(context, OpenEmsNamespace.this.minReadRole, "reading");

			Channel<?> channel = this.resolveChannel();
			Object value = channel.value().get();

			if (value == null) {
				return new DataValue(Variant.NULL_VALUE, new StatusCode(StatusCodes.Bad_WaitingForInitialData));
			}

			return new DataValue(new Variant(value), StatusCode.GOOD);
		}

		@Override
		public void setValue(AttributeContext context, VariableNode node, DataValue value) throws UaException {
			Channel<?> channel = this.resolveChannel();

			if (!(channel instanceof WriteChannel<?> writeChannel)) {
				throw new UaException(StatusCodes.Bad_NotWritable, "Channel is not writable");
			}

			this.requireRole(context, OpenEmsNamespace.this.minWriteRole, "writing");

			Object typedValue;
			try {
				typedValue = TypeUtils.getAsType(writeChannel.getType(), value.getValue().getValue());
			} catch (IllegalArgumentException e) {
				throw new UaException(StatusCodes.Bad_TypeMismatch, e.getMessage());
			}

			OpenEmsNamespace.this.apiWorker.addValue(writeChannel, new WritePojo(typedValue));
		}

		/**
		 * Validates that the session user has at least the required {@link Role}.
		 *
		 * @param context      the attribute context
		 * @param requiredRole the minimum required role
		 * @param action       description for error message
		 * @throws UaException if the user lacks the required role
		 */
		private void requireRole(AttributeContext context, Role requiredRole, String action) throws UaException {
			Optional<Session> session = context.getSession();
			if (session.isEmpty()) {
				throw new UaException(StatusCodes.Bad_UserAccessDenied, "No session present");
			}
			Object identity = session.get().getIdentityObject();
			if (!(identity instanceof User user)) {
				throw new UaException(StatusCodes.Bad_UserAccessDenied, "No authenticated user");
			}
			if (!user.getRole().isAtLeast(requiredRole)) {
				throw new UaException(StatusCodes.Bad_UserAccessDenied,
						"Role " + user.getRole() + " insufficient for " + action);
			}
		}
	}
}
