package io.openems.edge.controller.api.rest.ecowitt;

import io.openems.common.channel.Unit;
import io.openems.common.types.OpenemsType;
import io.openems.edge.common.channel.Doc;
import io.openems.edge.common.component.OpenemsComponent;
import io.openems.edge.controller.api.rest.api.RestEndpoint;
import io.openems.edge.thermometer.api.Thermometer;
import io.openems.edge.controller.api.Controller;

public interface EcowittEndpoint extends Controller, OpenemsComponent, RestEndpoint, Thermometer {

	public enum ChannelId implements io.openems.edge.common.channel.ChannelId {
		
		WINDSPEED(Doc.of(OpenemsType.DOUBLE).unit(Unit.KILOMETERS_PER_HOUR)),
		WINDDIRECTION(Doc.of(OpenemsType.DOUBLE).unit(Unit.DECIMAL_DEGREE)),
		BAROMETRICPRESSURE(Doc.of(OpenemsType.DOUBLE).unit(Unit.BAR)),
		HUMIDITY(Doc.of(OpenemsType.DOUBLE).unit(Unit.PERCENT)),
		SOLARRADIATION(Doc.of(OpenemsType.DOUBLE).unit(Unit.WATT_PER_SQUAREMETER)),
		UVINDEX(Doc.of(OpenemsType.DOUBLE).unit(Unit.NONE)),
		RAINRATE(Doc.of(OpenemsType.DOUBLE).unit(Unit.MILLIMETRE)),
		HOURLYRAIN(Doc.of(OpenemsType.DOUBLE).unit(Unit.MILLIMETRE))
		;

		private final Doc doc;

		private ChannelId(Doc doc) {
			this.doc = doc;
		}

		@Override
		public Doc doc() {
			return this.doc;
		}
	}

}
