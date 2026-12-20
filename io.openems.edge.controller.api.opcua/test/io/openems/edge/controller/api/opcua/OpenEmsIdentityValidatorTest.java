package io.openems.edge.controller.api.opcua;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;

import org.eclipse.milo.opcua.stack.core.UaException;
import org.eclipse.milo.opcua.stack.core.types.builtin.ByteString;
import org.eclipse.milo.opcua.stack.core.types.structured.AnonymousIdentityToken;
import org.eclipse.milo.opcua.stack.core.types.structured.UserNameIdentityToken;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.openems.edge.common.test.DummyUser;
import io.openems.edge.common.test.DummyUserService;

public class OpenEmsIdentityValidatorTest {

	private OpenEmsIdentityValidator validator;
	private DummyUserService userService;

	@BeforeEach
	public void setUp() {
		this.userService = new DummyUserService(DummyUser.DUMMY_ADMIN);
		this.validator = new OpenEmsIdentityValidator(this.userService);
	}

	@Test
	public void testValidUserNameToken() throws Exception {
		var token = new UserNameIdentityToken(//
				null, //
				"admin", //
				ByteString.of("admin".getBytes(StandardCharsets.UTF_8)), //
				null);

		var user = this.validator.validateIdentityToken(null, token, null, null);

		assertNotNull(user);
		assertEquals("admin", user.getName());
	}

	@Test
	public void testInvalidCredentials() {
		var token = new UserNameIdentityToken(//
				null, //
				"admin", //
				ByteString.of("wrongpassword".getBytes(StandardCharsets.UTF_8)), //
				null);

		assertThrows(UaException.class, () -> this.validator.validateIdentityToken(null, token, null, null));
	}

	@Test
	public void testUnknownUser() {
		var token = new UserNameIdentityToken(//
				null, //
				"unknown", //
				ByteString.of("admin".getBytes(StandardCharsets.UTF_8)), //
				null);

		assertThrows(UaException.class, () -> this.validator.validateIdentityToken(null, token, null, null));
	}

	@Test
	public void testAnonymousTokenRejected() {
		var token = new AnonymousIdentityToken(null);

		assertThrows(UaException.class, () -> this.validator.validateIdentityToken(null, token, null, null));
	}

	@Test
	public void testNullPassword() {
		var token = new UserNameIdentityToken(//
				null, //
				"admin", //
				null, //
				null);

		assertThrows(UaException.class, () -> this.validator.validateIdentityToken(null, token, null, null));
	}

	@Test
	public void testEmptyPassword() {
		var token = new UserNameIdentityToken(//
				null, //
				"admin", //
				ByteString.of(new byte[0]), //
				null);

		assertThrows(UaException.class, () -> this.validator.validateIdentityToken(null, token, null, null));
	}
}
