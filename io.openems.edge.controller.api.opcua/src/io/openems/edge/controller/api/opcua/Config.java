package io.openems.edge.controller.api.opcua;

import org.osgi.service.metatype.annotations.AttributeDefinition;
import org.osgi.service.metatype.annotations.AttributeType;
import org.osgi.service.metatype.annotations.ObjectClassDefinition;

import io.openems.common.session.Role;

@ObjectClassDefinition(//
		name = "Controller Api OPC UA", //
		description = "This controller provides an OPC UA server interface.")
@interface Config {

	@AttributeDefinition(name = "Component-ID", description = "Unique ID of this Component")
	String id() default "ctrlApiOpcUa0";

	@AttributeDefinition(name = "Alias", description = "Human-readable name of this Component; defaults to Component-ID")
	String alias() default "";

	@AttributeDefinition(name = "Is enabled?", description = "Is this Component enabled?")
	boolean enabled() default true;

	@AttributeDefinition(name = "Port", description = "The TCP port on which the OPC UA server listens for connections.")
	int port() default 4840;

	@AttributeDefinition(name = "Hostname", description = "Advertised hostname or IP address for OPC UA endpoint discovery.")
	String hostname() default "localhost";

	@AttributeDefinition(name = "Allow unencrypted endpoint?", description = "If enabled, exposes an additional SecurityPolicy.None endpoint without transport encryption. Keep disabled in production.")
	boolean allowUnencryptedEndpoint() default false;

	@AttributeDefinition(name = "Keystore Password", description = "Password for the OPC UA server keystore (PKCS12).", type = AttributeType.PASSWORD)
	String keystorePassword() default "changeit";

	@AttributeDefinition(name = "Api-Timeout", description = "Sets the timeout in seconds for updates on Channels set by this Api. '0' disables timeout.")
	int apiTimeout() default 60;

	@AttributeDefinition(name = "Minimum Read Role", description = "Minimum role required to read channel values.")
	Role minReadRole() default Role.GUEST;

	@AttributeDefinition(name = "Minimum Write Role", description = "Minimum role required to write channel values.")
	Role minWriteRole() default Role.OWNER;

	String webconsole_configurationFactory_nameHint() default "Controller Api OPC UA [{id}]";
}
