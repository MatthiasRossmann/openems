package io.openems.edge.controller.api.opcua;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.security.Key;
import java.security.KeyPair;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;

import org.eclipse.milo.opcua.stack.core.util.SelfSignedCertificateBuilder;
import org.eclipse.milo.opcua.stack.core.util.SelfSignedCertificateGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.common.net.InetAddresses;

class KeyStoreLoader {

	private static final Logger LOG = LoggerFactory.getLogger(KeyStoreLoader.class);

	private static final String KEY_STORE_TYPE = "PKCS12";
	private static final String SERVER_ALIAS = "server-ai";
	private static final String DEFAULT_PASSWORD = "changeit";
	private static final String APPLICATION_URI = "urn:openems:opcua:server";

	private X509Certificate serverCertificate;
	private KeyPair serverKeyPair;

	/**
	 * Loads or creates the server keystore.
	 *
	 * @param baseDir  the directory containing the keystore file
	 * @param password the keystore password
	 * @return this
	 * @throws Exception on error
	 */
	public KeyStoreLoader load(File baseDir, String password) throws Exception {
		return this.load(baseDir, password, "localhost");
	}

	/**
	 * Loads or creates the server keystore, adding the given hostname or IP address
	 * to the generated self-signed certificate's Subject Alternative Names.
	 *
	 * @param baseDir  the directory containing the keystore file
	 * @param password the keystore password
	 * @param hostname advertised hostname or IP address
	 * @return this
	 * @throws Exception on error
	 */
	public KeyStoreLoader load(File baseDir, String password, String hostname) throws Exception {
		if (!baseDir.exists() && !baseDir.mkdirs()) {
			throw new IllegalStateException("Unable to create OPC UA security directory: " + baseDir.getAbsolutePath());
		}

		if (DEFAULT_PASSWORD.equals(password)) {
			LOG.warn("Using default OPC UA keystore password. Configure a custom password for production deployments.");
		}

		char[] passwordChars = password.toCharArray();
		KeyStore keyStore = KeyStore.getInstance(KEY_STORE_TYPE);
		File serverKeyStore = new File(baseDir, "server.pfx");

		if (!serverKeyStore.exists()) {
			keyStore.load(null, passwordChars);

			KeyPair keyPair = SelfSignedCertificateGenerator.generateRsaKeyPair(2048);

			SelfSignedCertificateBuilder builder = new SelfSignedCertificateBuilder(keyPair) //
					.setCommonName("OpenEMS OPC UA Server") //
					.setOrganization("OpenEMS") //
					.setOrganizationalUnit("Edge") //
					.setApplicationUri(APPLICATION_URI) //
					.addDnsName("localhost") //
					.addIpAddress("127.0.0.1");

			if (hostname != null && !hostname.isBlank() && !"localhost".equalsIgnoreCase(hostname)
					&& !"127.0.0.1".equals(hostname)) {
				if (InetAddresses.isInetAddress(hostname)) {
					builder.addIpAddress(hostname);
				} else {
					builder.addDnsName(hostname);
				}
			}

			X509Certificate certificate = builder.build();

			keyStore.setKeyEntry(SERVER_ALIAS, keyPair.getPrivate(), passwordChars,
					new X509Certificate[] { certificate });

			try (var fos = new FileOutputStream(serverKeyStore)) {
				keyStore.store(fos, passwordChars);
			}

			this.serverCertificate = certificate;
			this.serverKeyPair = keyPair;
		} else {
			try (var fis = new FileInputStream(serverKeyStore)) {
				keyStore.load(fis, passwordChars);
			}

			Key serverPrivateKey = keyStore.getKey(SERVER_ALIAS, passwordChars);
			Certificate certificate = keyStore.getCertificate(SERVER_ALIAS);
			if (!(serverPrivateKey instanceof PrivateKey privateKey)
					|| !(certificate instanceof X509Certificate x509Certificate)) {
				throw new IllegalStateException("Keystore [" + serverKeyStore.getAbsolutePath()
						+ "] is missing private key or X.509 certificate for alias [" + SERVER_ALIAS + "]");
			}
			PublicKey serverPublicKey = x509Certificate.getPublicKey();
			this.serverCertificate = x509Certificate;
			this.serverKeyPair = new KeyPair(serverPublicKey, privateKey);
		}

		return this;
	}

	/**
	 * Gets the loaded or generated server certificate.
	 *
	 * @return the {@link X509Certificate}
	 */
	public X509Certificate getServerCertificate() {
		return this.serverCertificate;
	}

	/**
	 * Gets the loaded or generated server key pair.
	 *
	 * @return the {@link KeyPair}
	 */
	public KeyPair getServerKeyPair() {
		return this.serverKeyPair;
	}
}
