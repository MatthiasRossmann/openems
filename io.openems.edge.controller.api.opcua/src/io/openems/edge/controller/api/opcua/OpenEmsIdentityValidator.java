package io.openems.edge.controller.api.opcua;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

import org.eclipse.milo.opcua.sdk.server.Session;
import org.eclipse.milo.opcua.sdk.server.identity.IdentityValidator;
import org.eclipse.milo.opcua.stack.core.StatusCodes;
import org.eclipse.milo.opcua.stack.core.UaException;
import org.eclipse.milo.opcua.stack.core.types.builtin.ByteString;
import org.eclipse.milo.opcua.stack.core.types.structured.AnonymousIdentityToken;
import org.eclipse.milo.opcua.stack.core.types.structured.SignatureData;
import org.eclipse.milo.opcua.stack.core.types.structured.UserIdentityToken;
import org.eclipse.milo.opcua.stack.core.types.structured.UserNameIdentityToken;
import org.eclipse.milo.opcua.stack.core.types.structured.UserTokenPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.openems.edge.common.user.User;
import io.openems.edge.common.user.UserService;

public class OpenEmsIdentityValidator implements IdentityValidator<User> {

	private final Logger log = LoggerFactory.getLogger(OpenEmsIdentityValidator.class);
	private final UserService userService;

	public OpenEmsIdentityValidator(UserService userService) {
		this.userService = userService;
	}

	@Override
	public User validateIdentityToken(Session session, UserIdentityToken token, UserTokenPolicy tokenPolicy,
			SignatureData tokenSignature) throws UaException {
		if (token instanceof AnonymousIdentityToken) {
			throw new UaException(StatusCodes.Bad_IdentityTokenRejected, "Anonymous access is not allowed");
		}

		if (token instanceof UserNameIdentityToken userToken) {
			String username = userToken.getUserName();
			ByteString passwordBytes = userToken.getPassword();

			String password = "";
			if (passwordBytes != null && passwordBytes.bytes() != null) {
				password = new String(passwordBytes.bytes(), StandardCharsets.UTF_8);
			}

			Optional<User> user = this.userService.authenticate(username, password);
			if (user.isPresent()) {
				return user.get();
			}
			this.log.warn("Authentication failed for user: {}", username);
			throw new UaException(StatusCodes.Bad_IdentityTokenRejected, "Authentication failed");
		}

		throw new UaException(StatusCodes.Bad_IdentityTokenRejected, "Unsupported identity token type");
	}
}
