package io.openems.edge.controller.api.opcua;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class KeyStoreLoaderTest {

	@TempDir
	private Path tempDir;

	@Test
	public void testCreateAndReloadKeyStoreWithCustomHostname() throws Exception {
		var password = "test-strong-password";
		var hostname = "edge.example.local";

		var created = new KeyStoreLoader().load(this.tempDir.toFile(), password, hostname);

		assertTrue(Files.exists(this.tempDir.resolve("server.pfx")));
		assertNotNull(created.getServerKeyPair());
		var cert = created.getServerCertificate();
		assertNotNull(cert);

		var subject = cert.getSubjectX500Principal().getName();
		assertTrue(subject.contains("CN=OpenEMS OPC UA Server"));
		assertFalse(subject.contains("Oberfahlheim"));

		var sans = cert.getSubjectAlternativeNames().stream() //
				.map(List::getLast) //
				.map(String::valueOf) //
				.toList();
		assertTrue(sans.contains("localhost"));
		assertTrue(sans.contains("127.0.0.1"));
		assertTrue(sans.contains(hostname));

		var reloaded = new KeyStoreLoader().load(this.tempDir.toFile(), password, hostname);
		assertEquals(cert, reloaded.getServerCertificate());
	}

	@Test
	public void testCreateKeyStoreWithCustomIpAddress() throws Exception {
		var loader = new KeyStoreLoader().load(this.tempDir.toFile(), "test-password", "192.168.10.20");
		var sans = loader.getServerCertificate().getSubjectAlternativeNames().stream() //
				.map(List::getLast) //
				.map(String::valueOf) //
				.toList();
		assertTrue(sans.contains("192.168.10.20"));
	}

	@Test
	public void testWrongPasswordFails() throws Exception {
		new KeyStoreLoader().load(this.tempDir.toFile(), "correct-password", "localhost");

		assertThrows(Exception.class,
				() -> new KeyStoreLoader().load(this.tempDir.toFile(), "wrong-password", "localhost"));
	}
}
