package io.openems.edge.controller.api.opcua;

import io.openems.common.session.Role;
import io.openems.common.test.AbstractComponentConfig;

@SuppressWarnings("all")
public class MyConfig extends AbstractComponentConfig implements Config {

	protected static class Builder {
		private String id;
		private String alias = "";
		private boolean enabled = true;
		private int port;
		private String hostname = "localhost";
		private boolean allowUnencryptedEndpoint = false;
		private String keystorePassword = "changeit";
		private int apiTimeout = 60;
		private Role minReadRole = Role.GUEST;
		private Role minWriteRole = Role.OWNER;

		private Builder() {
		}

		public Builder setId(String id) {
			this.id = id;
			return this;
		}

		public Builder setAlias(String alias) {
			this.alias = alias;
			return this;
		}

		public Builder setEnabled(boolean enabled) {
			this.enabled = enabled;
			return this;
		}

		public Builder setPort(int port) {
			this.port = port;
			return this;
		}

		public Builder setHostname(String hostname) {
			this.hostname = hostname;
			return this;
		}

		public Builder setAllowUnencryptedEndpoint(boolean allowUnencryptedEndpoint) {
			this.allowUnencryptedEndpoint = allowUnencryptedEndpoint;
			return this;
		}

		public Builder setKeystorePassword(String keystorePassword) {
			this.keystorePassword = keystorePassword;
			return this;
		}

		public Builder setApiTimeout(int apiTimeout) {
			this.apiTimeout = apiTimeout;
			return this;
		}

		public Builder setMinReadRole(Role minReadRole) {
			this.minReadRole = minReadRole;
			return this;
		}

		public Builder setMinWriteRole(Role minWriteRole) {
			this.minWriteRole = minWriteRole;
			return this;
		}

		public MyConfig build() {
			return new MyConfig(this);
		}
	}

	/**
	 * Creates a Config builder.
	 *
	 * @return a Config builder
	 */
	protected static Builder create() {
		return new Builder();
	}

	private final Builder builder;

	private MyConfig(Builder builder) {
		super(Config.class, builder.id);
		this.builder = builder;
	}

	@Override
	public String alias() {
		return this.builder.alias;
	}

	@Override
	public boolean enabled() {
		return this.builder.enabled;
	}

	@Override
	public int port() {
		return this.builder.port;
	}

	@Override
	public String hostname() {
		return this.builder.hostname;
	}

	@Override
	public boolean allowUnencryptedEndpoint() {
		return this.builder.allowUnencryptedEndpoint;
	}

	@Override
	public String keystorePassword() {
		return this.builder.keystorePassword;
	}

	@Override
	public int apiTimeout() {
		return this.builder.apiTimeout;
	}

	@Override
	public Role minReadRole() {
		return this.builder.minReadRole;
	}

	@Override
	public Role minWriteRole() {
		return this.builder.minWriteRole;
	}

	@Override
	public String webconsole_configurationFactory_nameHint() {
		return "Controller Api OPC UA [" + this.builder.id + "]";
	}
}
