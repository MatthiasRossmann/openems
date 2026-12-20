package io.openems.edge.controller.api.opcua;

import static io.openems.common.test.TestUtils.findRandomOpenPortOnAllLocalInterfaces;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.util.Optional;

import org.eclipse.milo.opcua.sdk.server.Session;
import org.eclipse.milo.opcua.sdk.server.nodes.AttributeContext;
import org.eclipse.milo.opcua.stack.core.StatusCodes;
import org.eclipse.milo.opcua.stack.core.UaException;
import org.eclipse.milo.opcua.stack.core.security.SecurityPolicy;
import org.eclipse.milo.opcua.stack.core.types.builtin.DataValue;
import org.eclipse.milo.opcua.stack.core.types.builtin.StatusCode;
import org.eclipse.milo.opcua.stack.core.types.builtin.Variant;
import org.eclipse.milo.opcua.stack.core.types.enumerated.MessageSecurityMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.openems.common.session.Role;
import io.openems.edge.common.sum.DummySum;
import io.openems.edge.common.test.AbstractComponentTest.TestCase;
import io.openems.edge.common.test.DummyComponentManager;
import io.openems.edge.common.test.DummyUser;
import io.openems.edge.common.test.DummyUserService;
import io.openems.edge.common.user.User;
import io.openems.edge.controller.test.ControllerTest;
import io.openems.edge.ess.test.DummyManagedSymmetricEss;

public class OpcUaApiImplTest {

	@TempDir
	private Path tempDir;

	private static AttributeContext createContext(OpcUaApiImpl sut, User user) {
		var session = mock(Session.class);
		when(session.getIdentityObject()).thenReturn(user);
		return new AttributeContext(sut.getServerHandler().getServer(), session);
	}

	@Test
	public void testActivationSecureByDefault() throws Exception {
		int port = findRandomOpenPortOnAllLocalInterfaces();
		var sut = new OpcUaApiImpl(this.tempDir.toFile());
		var test = new ControllerTest(sut) //
				.addReference("componentManager", new DummyComponentManager()) //
				.addReference("userService", new DummyUserService(DummyUser.DUMMY_ADMIN)) //
				.activate(MyConfig.create() //
						.setId("ctrlApiOpcUa0") //
						.setAlias("") //
						.setEnabled(true) //
						.setPort(port) //
						.setKeystorePassword("test-password") //
						.build());
		try {
			test.next(new TestCase());

			assertEquals(Boolean.FALSE, sut.getUnableToStart().get());
			var endpoints = sut.getServerHandler().getServer().getConfig().getEndpoints();
			assertEquals(1, endpoints.size());
			var endpoint = endpoints.iterator().next();
			assertEquals(SecurityPolicy.Basic256Sha256, endpoint.getSecurityPolicy());
			assertEquals(MessageSecurityMode.SignAndEncrypt, endpoint.getSecurityMode());
			assertEquals("localhost", endpoint.getHostname());
		} finally {
			test.deactivate();
		}
	}

	@Test
	public void testActivationWithUnencryptedEndpointAndHostname() throws Exception {
		int port = findRandomOpenPortOnAllLocalInterfaces();
		var sut = new OpcUaApiImpl(this.tempDir.toFile());
		var test = new ControllerTest(sut) //
				.addReference("componentManager", new DummyComponentManager()) //
				.addReference("userService", new DummyUserService(DummyUser.DUMMY_ADMIN)) //
				.activate(MyConfig.create() //
						.setId("ctrlApiOpcUa0") //
						.setAlias("") //
						.setEnabled(true) //
						.setPort(port) //
						.setHostname("127.0.0.1") //
						.setAllowUnencryptedEndpoint(true) //
						.setKeystorePassword("test-password") //
						.build());
		try {
			test.next(new TestCase());

			assertEquals(Boolean.FALSE, sut.getUnableToStart().get());
			var endpoints = sut.getServerHandler().getServer().getConfig().getEndpoints();
			assertEquals(2, endpoints.size());
			assertTrue(endpoints.stream().anyMatch(e -> e.getSecurityPolicy() == SecurityPolicy.Basic256Sha256
					&& e.getSecurityMode() == MessageSecurityMode.SignAndEncrypt));
			assertTrue(endpoints.stream().anyMatch(e -> e.getSecurityPolicy() == SecurityPolicy.None
					&& e.getSecurityMode() == MessageSecurityMode.None));
			assertTrue(endpoints.stream().allMatch(e -> "127.0.0.1".equals(e.getHostname())));
		} finally {
			test.deactivate();
		}
	}

	@Test
	public void testDisabledComponent() throws Exception {
		int disabledPort = findRandomOpenPortOnAllLocalInterfaces();
		var sut = new OpcUaApiImpl(this.tempDir.toFile());
		var test = new ControllerTest(sut) //
				.addReference("componentManager", new DummyComponentManager()) //
				.addReference("userService", new DummyUserService(DummyUser.DUMMY_ADMIN)) //
				.activate(MyConfig.create() //
						.setId("ctrlApiOpcUa1") //
						.setAlias("") //
						.setEnabled(false) //
						.setPort(disabledPort) //
						.build());
		try {
			test.next(new TestCase());
			assertNull(sut.getServerHandler());
		} finally {
			test.deactivate();
		}
	}

	@Test
	public void testNamespaceReadWriteRolesAndApiWorker() throws Exception {
		int port = findRandomOpenPortOnAllLocalInterfaces();
		var sum = new DummySum() //
				.withEssSoc(50);
		var ess0 = new DummyManagedSymmetricEss("ess0");
		var sut = new OpcUaApiImpl(this.tempDir.toFile());
		var test = new ControllerTest(sut) //
				.addReference("componentManager", new DummyComponentManager()) //
				.addReference("userService",
						new DummyUserService(DummyUser.DUMMY_GUEST, DummyUser.DUMMY_OWNER, DummyUser.DUMMY_ADMIN)) //
				.addComponent(sum) //
				.addComponent(ess0) //
				.activate(MyConfig.create() //
						.setId("ctrlApiOpcUa0") //
						.setAlias("") //
						.setEnabled(true) //
						.setPort(port) //
						.setKeystorePassword("test-password") //
						.setApiTimeout(60) //
						.setMinReadRole(Role.GUEST) //
						.setMinWriteRole(Role.OWNER) //
						.build());
		try {
			test.next(new TestCase());
			sut.getServerHandler().synchronizeNamespace();
			var namespace = sut.getServerHandler().getNamespace();

			var guestCtx = createContext(sut, DummyUser.DUMMY_GUEST);

			// Read defined channel value
			var socNode = namespace.getChannelNode("_sum/EssSoc");
			assertNotNull(socNode);
			var socValue = socNode.getAttributeDelegate().getValue(guestCtx, socNode);
			assertEquals(StatusCode.GOOD, socValue.getStatusCode());
			assertEquals(50, socValue.getValue().getValue());

			// Read undefined channel value -> Bad_WaitingForInitialData
			var gridNode = namespace.getChannelNode("_sum/GridActivePower");
			assertNotNull(gridNode);
			var gridValue = gridNode.getAttributeDelegate().getValue(guestCtx, gridNode);
			assertEquals(StatusCodes.Bad_WaitingForInitialData, gridValue.getStatusCode().getValue());

			// Writing to read-only channel -> Bad_NotWritable
			var ownerCtx = createContext(sut, DummyUser.DUMMY_OWNER);
			var notWritableEx = assertThrows(UaException.class,
					() -> socNode.getAttributeDelegate().setValue(ownerCtx, socNode, new DataValue(new Variant(75))));
			assertEquals(StatusCodes.Bad_NotWritable, notWritableEx.getStatusCode().getValue());

			// Writing with insufficient role -> Bad_UserAccessDenied
			var writeNode = namespace.getChannelNode("ess0/SetActivePowerEquals");
			assertNotNull(writeNode);
			var deniedEx = assertThrows(UaException.class, () -> writeNode.getAttributeDelegate().setValue(guestCtx,
					writeNode, new DataValue(new Variant(5000))));
			assertEquals(StatusCodes.Bad_UserAccessDenied, deniedEx.getStatusCode().getValue());

			// Writing invalid type -> Bad_TypeMismatch
			var mismatchEx = assertThrows(UaException.class, () -> writeNode.getAttributeDelegate().setValue(ownerCtx,
					writeNode, new DataValue(new Variant("not-a-number"))));
			assertEquals(StatusCodes.Bad_TypeMismatch, mismatchEx.getStatusCode().getValue());

			// Valid write enqueues into ApiWorker and applies on Controller#run()
			writeNode.getAttributeDelegate().setValue(ownerCtx, writeNode, new DataValue(new Variant(5000)));
			assertFalse(ess0.getSetActivePowerEqualsChannel().getNextWriteValue().isPresent());

			test.next(new TestCase());

			assertEquals(Optional.of(5000), ess0.getSetActivePowerEqualsChannel().getNextWriteValue());
			assertEquals("ess0/SetActivePowerEquals:5000", sut.getApiWorkerLogChannel().getNextValue().get());
		} finally {
			test.deactivate();
		}
	}

	@Test
	public void testMinReadRoleEnforced() throws Exception {
		int port = findRandomOpenPortOnAllLocalInterfaces();
		var sum = new DummySum().withEssSoc(42);
		var sut = new OpcUaApiImpl(this.tempDir.toFile());
		var test = new ControllerTest(sut) //
				.addReference("componentManager", new DummyComponentManager()) //
				.addReference("userService", new DummyUserService(DummyUser.DUMMY_GUEST, DummyUser.DUMMY_OWNER)) //
				.addComponent(sum) //
				.activate(MyConfig.create() //
						.setId("ctrlApiOpcUa0") //
						.setAlias("") //
						.setEnabled(true) //
						.setPort(port) //
						.setKeystorePassword("test-password") //
						.setMinReadRole(Role.OWNER) //
						.setMinWriteRole(Role.ADMIN) //
						.build());
		try {
			test.next(new TestCase());
			sut.getServerHandler().synchronizeNamespace();
			var namespace = sut.getServerHandler().getNamespace();

			var socNode = namespace.getChannelNode("_sum/EssSoc");
			assertNotNull(socNode);

			var guestCtx = createContext(sut, DummyUser.DUMMY_GUEST);
			var deniedEx = assertThrows(UaException.class,
					() -> socNode.getAttributeDelegate().getValue(guestCtx, socNode));
			assertEquals(StatusCodes.Bad_UserAccessDenied, deniedEx.getStatusCode().getValue());

			var ownerCtx = createContext(sut, DummyUser.DUMMY_OWNER);
			var val = socNode.getAttributeDelegate().getValue(ownerCtx, socNode);
			assertEquals(42, val.getValue().getValue());
		} finally {
			test.deactivate();
		}
	}
}
