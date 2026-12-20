package io.openems.edge.controller.api.rest.ecowitt;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.jetty.http.HttpStatus;
import org.eclipse.jetty.server.Request;
import org.eclipse.jetty.server.Response;
import org.eclipse.jetty.util.Fields;
import org.osgi.service.cm.ConfigurationAdmin;
import org.osgi.service.component.ComponentContext;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.ConfigurationPolicy;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.component.annotations.ReferenceCardinality;
import org.osgi.service.component.annotations.ReferencePolicy;
import org.osgi.service.component.annotations.ReferencePolicyOption;
import org.osgi.service.metatype.annotations.Designate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.openems.common.exceptions.OpenemsError.OpenemsNamedException;
import io.openems.edge.common.component.AbstractOpenemsComponent;
import io.openems.edge.common.component.OpenemsComponent;
import io.openems.edge.common.user.User;
import io.openems.edge.controller.api.Controller;
import io.openems.edge.controller.api.rest.api.RestApi;
import io.openems.edge.thermometer.api.Thermometer;

@Designate(ocd = Config.class, factory = true)
@Component(//
		name = "Controller.io.openems.edge.controller.api.rest.ecowitt", //
		immediate = true, //
		configurationPolicy = ConfigurationPolicy.REQUIRE //
)
public class EcowittEndpointImpl extends AbstractOpenemsComponent implements Controller, EcowittEndpoint, OpenemsComponent {
	private final Logger log = LoggerFactory.getLogger(EcowittEndpointImpl.class);
	public EcowittEndpointImpl() {
		super(//
				OpenemsComponent.ChannelId.values(), //
				Controller.ChannelId.values(), //
				Thermometer.ChannelId.values(), //
				EcowittEndpoint.ChannelId.values() //
		);
	}
	
	@Reference
	protected ConfigurationAdmin cm;
	
	private RestApi api = null;
	
	@Reference(policy = ReferencePolicy.STATIC, policyOption = ReferencePolicyOption.GREEDY, cardinality = ReferenceCardinality.MANDATORY)
	void setRestApi(RestApi api) {
		if(this.api != null) {
			this.api.removeEndpoint(this);
		}
		this.api = api;
		api.addEndpoint(this);	
	}

	@Activate
	void activate(ComponentContext context, Config config) {
		super.activate(context, config.id(), config.alias(), config.enabled());
		OpenemsComponent.updateReferenceFilter(cm, this.servicePid(), "RestApi", config.restApi());
	}

	@Deactivate
	protected void deactivate() {
		if (this.api != null) {
			this.api.removeEndpoint(this);
		}
		super.deactivate();
	}

	@Override
	public boolean requiresAuthentication() {
		return false;
	}

	@Override
	public List<List<String>> endpoints() {
		return new ArrayList<List<String>>() {{add(new ArrayList<String>() {{add("data"); add("report");}});}};
	}

	@Override
	public boolean handleRest(User user, List<String> targets, Request  request,
			Response response) throws IOException, OpenemsNamedException {
		Fields params = null;
		try {
			params = Request.getParameters(request);
		} catch (Exception e) {
			log.error("Error while parsing Ecowitt data: " + e.getMessage());
			return false;
		}
		for(Fields.Field field : params) {
			switch(field.getName()) {
			case "tempf":
				double temp = Double.parseDouble(field.getValue());
				this._setTemperature((int) ((temp-32)/0.18));
				break;
			case "baromrelin":
				double pressure = Double.parseDouble(field.getValue());
				this.channel(EcowittEndpoint.ChannelId.BAROMETRICPRESSURE).setNextValue(pressure/29.53);
				break;
			case "winddir":
				double direction = Double.parseDouble(field.getValue());
				this.channel(EcowittEndpoint.ChannelId.WINDDIRECTION).setNextValue(direction);
				break;
			case "windspeedmph":
				double speed = Double.parseDouble(field.getValue());
				this.channel(EcowittEndpoint.ChannelId.WINDSPEED).setNextValue(speed*1.609344);
				break;
			case "rainratein":
				double rainrate = Double.parseDouble(field.getValue());
				this.channel(EcowittEndpoint.ChannelId.RAINRATE).setNextValue(rainrate*25.4);
				break;
			case "humidity":
				double humidity = Double.parseDouble(field.getValue());
				this.channel(EcowittEndpoint.ChannelId.HUMIDITY).setNextValue(humidity);
				break;
			case "solarradiation":
				double solarRadiation = Double.parseDouble(field.getValue());
				this.channel(EcowittEndpoint.ChannelId.SOLARRADIATION).setNextValue(solarRadiation);
				break;
			case "hourlyrainin":
				double hourlyrain = Double.parseDouble(field.getValue());
				this.channel(EcowittEndpoint.ChannelId.HOURLYRAIN).setNextValue(hourlyrain*25.4);
				break;
			case "uv":
				double uvindex = Double.parseDouble(field.getValue());
				this.channel(EcowittEndpoint.ChannelId.UVINDEX).setNextValue(uvindex);
				break;
			}
		}
		response.setStatus(HttpStatus.OK_200);
		return true;
	}

	@Override
	public void run() throws OpenemsNamedException {
		// TODO Auto-generated method stub
		
	}
}
