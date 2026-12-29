/*******************************************************************************
 * Copyright (c) 2026 Dev
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Dev - initial implementation
 *******************************************************************************/
package org.eclipse.fordiac.ide.test.library;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.fordiac.ide.library.LibraryManager;
import org.eclipse.fordiac.ide.library.download.AbstractLibraryPackageDownloader;
import org.eclipse.fordiac.ide.library.download.DownloadResult.Status;
import org.eclipse.fordiac.ide.library.download.HttpLibraryAuthentication;
import org.eclipse.fordiac.ide.library.download.HttpLibraryDownloader;
import org.eclipse.fordiac.ide.library.download.LibraryPackageTransport;
import org.eclipse.fordiac.ide.library.model.util.ManifestHelper;
import org.eclipse.fordiac.ide.library.preferences.HttpLibrarySource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.osgi.framework.FrameworkUtil;
import org.osgi.framework.Version;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;

@SuppressWarnings("nls")
class HttpLibraryDownloaderTest {

	private static final String MOTOR = "httptestmotor";
	private static final String SENSOR = "httptestsensor";
	private static final String DIRECTORY = "packages/release/";
	private static final String INDEX = "{\"formatVersion\":1,\"libraries\":[\"packages/release\"]}";
	private static final byte[] MANIFEST = manifest(MOTOR, "1.1.0");
	private static final String ARCHIVE = DIRECTORY + MOTOR + "-1.1.0.zip";
	private static SSLContext tls;
	private final Map<String, Response> responses = new ConcurrentHashMap<>();
	private final List<Request> requests = new CopyOnWriteArrayList<>();
	private final List<Request> redirected = new CopyOnWriteArrayList<>();
	private HttpServer http;
	private HttpsServer https;
	private HttpsServer storage;
	private HttpClient client;
	private LibraryPackageTransport transport;

	private record Response(int status, byte[] body, String redirect) {
	}

	private record Request(String path, String authorization) {
	}

	@BeforeAll
	static void configureTLS() throws Exception {
		final KeyStore keys = KeyStore.getInstance("PKCS12");
		try (var input = FrameworkUtil.getBundle(HttpLibraryDownloaderTest.class)
				.getEntry("data/http-sources/localhost.p12").openStream()) {
			keys.load(input, "test-password".toCharArray());
		}
		final KeyManagerFactory keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
		keyManagers.init(keys, "test-password".toCharArray());
		final TrustManagerFactory trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
		trust.init(keys);
		tls = SSLContext.getInstance("TLS");
		tls.init(keyManagers.getKeyManagers(), trust.getTrustManagers(), null);
	}

	@BeforeEach
	void startServers() throws Exception {
		http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		https = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		https.setHttpsConfigurator(new HttpsConfigurator(tls));
		storage = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		storage.setHttpsConfigurator(new HttpsConfigurator(tls));
		http.createContext("/", this::serve);
		https.createContext("/", this::serve);
		storage.createContext("/", exchange -> {
			redirected.add(new Request(exchange.getRequestURI().getPath(),
					exchange.getRequestHeaders().getFirst("Authorization")));
			send(exchange, new Response(200, zip(MOTOR + "-1.1.0/MANIFEST.MF", MANIFEST), null));
		});
		http.start();
		https.start();
		storage.start();
		client = HttpClient.newBuilder().sslContext(tls).connectTimeout(Duration.ofSeconds(5))
				.followRedirects(HttpClient.Redirect.NEVER).build();
		transport = new LibraryPackageTransport() {
			@Override
			public <T> HttpResponse<T> send(final HttpRequest request, final HttpResponse.BodyHandler<T> handler,
					final IProgressMonitor monitor) throws IOException {
				try {
					return client.send(request, handler);
				} catch (final InterruptedException e) {
					Thread.currentThread().interrupt();
					throw new IOException(e);
				}
			}
		};
		for (final String group : List.of("public", "engineering", "service", "user")) {
			put("/" + group + "/index.json", INDEX.getBytes(StandardCharsets.UTF_8));
			put("/" + group + "/" + DIRECTORY + "MANIFEST.MF",
					group.equals("service") ? manifest(SENSOR, "1.1.0") : MANIFEST);
			final String name = group.equals("service") ? SENSOR : MOTOR;
			put("/" + group + "/" + DIRECTORY + name + "-1.1.0.zip",
					zip(name + "-1.1.0/MANIFEST.MF", manifest(name, "1.1.0")));
		}
	}

	@AfterEach
	void stopServers() throws IOException {
		for (final HttpServer server : List.of(http, https, storage)) {
			server.stop(0);
		}
		client.close();
		for (final String name : List.of(MOTOR, SENSOR)) {
			final Path folder = downloadFolder(name);
			if (Files.exists(folder)) {
				try (var paths = Files.walk(folder)) {
					for (final Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
						Files.delete(path);
					}
				}
			}
		}
	}

	@Test
	void readsPublicCatalogueDependenciesAndArchive() throws Exception {
		final var downloader = publicSource();
		final var available = downloader.availableLibrariesAndVersions(null);
		assertEquals(Status.OK, available.status(), available::message);
		assertEquals(Map.of(MOTOR, List.of("1.1.0")), available.result());
		final var manifest = downloader.downloadManifest(MOTOR, Version.valueOf("1.1.0"), null);
		assertEquals(Status.OK, manifest.status(), manifest::message);
		assertArrayEquals(MANIFEST, Files.readAllBytes(manifest.result()));
		assertEquals(SENSOR, ManifestHelper.getManifest(manifest.result()).getDependencies().getRequired().getFirst()
				.getSymbolicName());
		final var archive = downloader.downloadLibrary(MOTOR, null, null, null);
		assertEquals(Status.OK, archive.status(), archive::message);
		assertArrayEquals(responses.get("/public/" + ARCHIVE).body(), Files.readAllBytes(archive.result()));
		assertTrue(requests.stream()
				.allMatch(request -> request.path().startsWith("/public/") && request.authorization() == null));
	}

	@Test
	void listsMultipleVersionsAndIgnoresRepeatedDirectories() {
		put("/public/index.json", """
				{"formatVersion":1,"libraries":["packages/release","packages/release/","older","sensor"]}
				""".getBytes(StandardCharsets.UTF_8));
		put("/public/older/MANIFEST.MF", manifest(MOTOR, "1.0.0"));
		put("/public/sensor/MANIFEST.MF", manifest(SENSOR, "2.0.0"));
		final var result = publicSource().availableLibrariesAndVersions(null);
		assertEquals(Status.OK, result.status(), result::message);
		assertEquals(Map.of(MOTOR, List.of("1.1.0", "1.0.0"), SENSOR, List.of("2.0.0")), result.result());
		assertEquals(4, requests.size());
	}

	@Test
	void rejectsDifferentDirectoriesWithTheSamePackageIdentity() {
		put("/public/index.json", """
				{"formatVersion":1,"libraries":["packages/release","duplicate"]}
				""".getBytes(StandardCharsets.UTF_8));
		put("/public/duplicate/MANIFEST.MF", MANIFEST);
		assertNotEquals(Status.OK, publicSource().availableLibraries(null).status());
	}

	@Test
	void usesTheVersionTextDeclaredInTheManifestForTheArchive() throws Exception {
		final byte[] manifest = manifest(MOTOR, "1.1");
		put("/public/" + DIRECTORY + "MANIFEST.MF", manifest);
		put("/public/" + DIRECTORY + MOTOR + "-1.1.zip", zip(MOTOR + "-1.1/MANIFEST.MF", manifest));
		final var result = publicSource().downloadLibrary(MOTOR, null, null, null);
		assertEquals(Status.OK, result.status(), result::message);
		assertTrue(requests.stream().anyMatch(request -> request.path().endsWith("-1.1.zip")));
		assertFalse(requests.stream().anyMatch(request -> request.path().endsWith("-1.1.0.zip")));
	}

	@ParameterizedTest
	@ValueSource(strings = { "{}", "null", "[]", "{\"formatVersion\":2,\"libraries\":[]}",
			"{\"formatVersion\":\"1\",\"libraries\":[]}", "{\"formatVersion\":1,\"libraries\":{}}",
			"{\"formatVersion\":1,\"libraries\":[null]}", "{\"formatVersion\":1,\"libraries\":[123]}" })
	void rejectsInvalidCatalogues(final String index) {
		put("/public/index.json", index.getBytes(StandardCharsets.UTF_8));
		assertNotEquals(Status.OK, publicSource().availableLibraries(null).status());
		assertEquals(1, requests.size());
	}

	@ParameterizedTest
	@ValueSource(strings = { "../other", "/other", "//other/path", "https://example.test/path", "a/../b", "a/./b",
			"%2e%2e/other", "a%2fb", "a%5cb", "%252e%252e/other", "a?b", "a#b", "a//b", "a//", "", "a/%00" })
	void rejectsDirectoriesOutsideTheSource(final String directory) {
		put("/public/index.json",
				("{\"formatVersion\":1,\"libraries\":[\"" + directory + "\"]}").getBytes(StandardCharsets.UTF_8));
		assertNotEquals(Status.OK, publicSource().availableLibraries(null).status());
		assertEquals(1, requests.size());
	}

	@ParameterizedTest
	@ValueSource(strings = { "<Manifest/>", "not XML",
			"<!DOCTYPE Manifest [<!ENTITY x SYSTEM 'file:///missing'>]><Manifest>&x;</Manifest>",
			"<Manifest Scope='Library'><Product SymbolicName='invalid.name'><VersionInfo Version='1.0.0' Author='test' Date='2026-01-01'/></Product></Manifest>",
			"<Manifest Scope='Library'><Dependencies><Required SymbolicName='sensor' Version='invalid'/></Dependencies><Product SymbolicName='motor'><VersionInfo Version='1.0.0' Author='test' Date='2026-01-01'/></Product></Manifest>" })
	void invalidManifestPreventsArchiveRequest(final String manifest) {
		put("/public/" + DIRECTORY + "MANIFEST.MF", manifest.getBytes(StandardCharsets.UTF_8));
		assertNotEquals(Status.OK, publicSource().downloadLibrary(MOTOR, null, null, null).status());
		assertFalse(requests.stream().anyMatch(request -> request.path().endsWith(".zip")));
	}

	@ParameterizedTest
	@ValueSource(ints = { 401, 403, 404, 500 })
	void missingOrInaccessibleManifestPreventsArchiveRequest(final int status) {
		responses.put("/public/" + DIRECTORY + "MANIFEST.MF", new Response(status, new byte[0], null));
		final var result = publicSource().downloadLibrary(MOTOR, null, null, null);
		assertNotEquals(Status.OK, result.status());
		assertTrue(result.message().contains("MANIFEST.MF"));
		assertFalse(requests.stream().anyMatch(request -> request.path().endsWith(".zip")));
	}

	@Test
	void revalidatesManifestBeforeDownloadingArchive() {
		final var downloader = publicSource();
		assertEquals(Status.OK, downloader.availableLibraries(null).status());
		put("/public/" + DIRECTORY + "MANIFEST.MF", manifest(MOTOR, "2.0.0"));
		assertNotEquals(Status.OK, downloader.downloadLibrary(MOTOR, null, null, null).status());
		assertFalse(requests.stream().anyMatch(request -> request.path().endsWith(".zip")));
	}

	@ParameterizedTest
	@ValueSource(strings = { "wrong-root/MANIFEST.MF", "httptestmotor-1.1.0/../MANIFEST.MF",
			"httptestmotor-1.1.0/data.txt" })
	void invalidArchiveKeepsThePreviousDownload(final String entry) throws Exception {
		final var downloader = publicSource();
		final var original = downloader.downloadLibrary(MOTOR, null, null, null);
		assertEquals(Status.OK, original.status(), original::message);
		final byte[] saved = Files.readAllBytes(original.result());
		put("/public/" + ARCHIVE, zip(entry, MANIFEST));
		final var result = downloader.downloadLibrary(MOTOR, null, null, null);
		assertNotEquals(Status.OK, result.status());
		assertTrue(result.message().contains("httptestmotor-1.1.0/"));
		if (!entry.endsWith("data.txt")) {
			assertTrue(result.message().contains(entry));
		}
		assertArrayEquals(saved, Files.readAllBytes(original.result()));
		try (var files = Files.list(original.result().getParent())) {
			assertFalse(files.anyMatch(path -> path.toString().endsWith(".part")));
		}
	}

	@Test
	void rejectsArchiveWhoseManifestDiffers() throws Exception {
		put("/public/" + ARCHIVE, zip(MOTOR + "-1.1.0/MANIFEST.MF", manifest(MOTOR, "1.0.0")));
		final var result = publicSource().downloadLibrary(MOTOR, null, null, null);
		assertNotEquals(Status.OK, result.status());
		assertTrue(result.message().contains("archive manifest"));
	}

	@Test
	void authenticatesEngineeringAndServiceGroups() {
		for (final String group : List.of("engineering", "service")) {
			final String name = group.equals("engineering") ? MOTOR : SENSOR;
			final var downloader = privateSource(group, group);
			assertEquals(List.of(name), downloader.availableLibraries(null).result());
			final var archive = downloader.downloadLibrary(name, null, null, null);
			assertEquals(Status.OK, archive.status(), archive::message);
		}
	}

	@Test
	void deniesOtherGroupsOnCatalogueManifestAndDirectArchiveRequests() throws Exception {
		final var result = privateSource("engineering", "service").availableLibraries(null);
		assertEquals(Status.CONFIG_ERROR, result.status());
		assertTrue(result.message().contains("403"));
		for (final String path : List.of("index.json", DIRECTORY + "MANIFEST.MF", ARCHIVE)) {
			final var request = HttpRequest.newBuilder(URI.create(address(https, "engineering") + path))
					.header("Authorization", basic("service")).build();
			assertEquals(403, client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode());
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "invalid" })
	void missingOrInvalidCredentialsReturnAuthenticationError(final String user) {
		final var authentication = user.isEmpty() ? HttpLibraryAuthentication.none()
				: HttpLibraryAuthentication.basic(user, "password");
		final var downloader = new HttpLibraryDownloader("missing", address(https, "engineering"), authentication,
				transport);
		final var result = downloader.availableLibraries(null);
		assertEquals(Status.CONFIG_ERROR, result.status());
		assertTrue(result.message().contains("401"));
	}

	@Test
	void credentialsNeverLeaveTheirHttpsOrigin() {
		responses.put("/engineering/" + ARCHIVE,
				new Response(302, new byte[0], address(storage, "objects") + "archive.zip"));
		final var result = privateSource("engineering", "engineering").downloadLibrary(MOTOR, null, null, null);
		assertEquals(Status.OK, result.status(), result::message);
		assertEquals(1, redirected.size());
		assertNull(redirected.getFirst().authorization());
	}

	@Test
	void rejectsUnencryptedBasicSourcesAndRedirects() {
		final var insecure = new HttpLibraryDownloader("insecure", address(http, "engineering"),
				HttpLibraryAuthentication.basic("engineering", "password"), transport);
		assertEquals(Status.CONFIG_ERROR, insecure.availableLibraries(null).status());
		assertTrue(requests.isEmpty());
		responses.put("/engineering/" + ARCHIVE, new Response(302, new byte[0], address(http, "public") + ARCHIVE));
		assertNotEquals(Status.OK,
				privateSource("engineering", "engineering").downloadLibrary(MOTOR, null, null, null).status());
		assertFalse(requests.stream().anyMatch(request -> request.path().startsWith("/public/")));
	}

	@Test
	void changingCredentialsDoesNotReuseAnotherUsersCatalogue() {
		final String base = address(https, "user");
		final var first = new HttpLibrarySource("Shared", base, true, "engineering", "password")
				.createDownloader(transport);
		assertEquals(List.of(MOTOR), first.availableLibraries(null).result());
		final var second = new HttpLibrarySource("Shared", base, true, "service", "password")
				.createDownloader(transport);
		assertEquals(List.of(SENSOR), second.availableLibraries(null).result());
		assertEquals(Status.NOT_FOUND, second.downloadLibrary(MOTOR, null, null, null).status());
	}

	@Test
	void respectsMetadataLimitsAndCancellation() {
		final String property = AbstractLibraryPackageDownloader.MAX_METADATA_BYTES_PROPERTY;
		final String previous = System.getProperty(property);
		try {
			System.setProperty(property, "16");
			assertNotEquals(Status.OK, publicSource().availableLibraries(null).status());
		} finally {
			if (previous == null) {
				System.clearProperty(property);
			} else {
				System.setProperty(property, previous);
			}
		}
		final var monitor = new NullProgressMonitor();
		monitor.setCanceled(true);
		final int before = requests.size();
		assertThrows(OperationCanceledException.class, () -> publicSource().availableLibraries(monitor));
		assertEquals(before, requests.size());
	}

	@Test
	void activationIsSharedAcrossSourceInstances() {
		final var first = publicSource();
		first.setActive(false);
		try {
			assertFalse(publicSource().isActive());
		} finally {
			first.setActive(true);
		}
	}

	private HttpLibraryDownloader publicSource() {
		return new HttpLibraryDownloader("Public", address(http, "public"), HttpLibraryAuthentication.none(),
				transport);
	}

	private HttpLibraryDownloader privateSource(final String group, final String user) {
		return new HttpLibrarySource(group, address(https, group), true, user, "password").createDownloader(transport);
	}

	private static String address(final HttpServer server, final String group) {
		return (server instanceof HttpsServer ? "https" : "http") + "://127.0.0.1:" + server.getAddress().getPort()
				+ '/' + group + '/';
	}

	private static String basic(final String user) {
		return "Basic " + Base64.getEncoder().encodeToString((user + ":password").getBytes(StandardCharsets.UTF_8));
	}

	private void put(final String path, final byte[] body) {
		responses.put(path, new Response(200, body, null));
	}

	private void serve(final HttpExchange exchange) throws IOException {
		final String path = exchange.getRequestURI().getPath();
		final String authorization = exchange.getRequestHeaders().getFirst("Authorization");
		requests.add(new Request(path, authorization));
		if (!path.startsWith("/public/")) {
			final boolean engineering = basic("engineering").equals(authorization);
			final boolean service = basic("service").equals(authorization);
			if (!engineering && !service) {
				exchange.getResponseHeaders().set("WWW-Authenticate", "Basic realm=\"libraries\", charset=\"UTF-8\"");
				send(exchange, new Response(401, new byte[0], null));
				return;
			}
			if (path.startsWith("/engineering/") && !engineering) {
				send(exchange, new Response(403, new byte[0], null));
				return;
			}
			if (path.startsWith("/user/")) {
				exchange.getResponseHeaders().set("Cache-Control", "private");
				final String groupPath = path.replaceFirst("/user/", engineering ? "/engineering/" : "/service/");
				send(exchange, responses.getOrDefault(groupPath, new Response(403, new byte[0], null)));
				return;
			}
		}
		send(exchange, responses.getOrDefault(path, new Response(404, new byte[0], null)));
	}

	private static void send(final HttpExchange exchange, final Response response) throws IOException {
		try (exchange) {
			if (response.redirect() != null) {
				exchange.getResponseHeaders().set("Location", response.redirect());
			}
			exchange.sendResponseHeaders(response.status(), response.body().length == 0 ? -1 : response.body().length);
			if (response.body().length != 0) {
				exchange.getResponseBody().write(response.body());
			}
		}
	}

	private static byte[] manifest(final String name, final String version) {
		return ("<?xml version=\"1.0\" encoding=\"UTF-8\"?><Manifest Scope=\"Library\">"
				+ "<Dependencies><Required SymbolicName=\"" + SENSOR + "\" Version=\"1.0.0\"/></Dependencies>"
				+ "<Product Name=\"Test\" SymbolicName=\"" + name + "\"><VersionInfo Version=\"" + version
				+ "\" Author=\"test\" Date=\"2026-01-01\"/></Product></Manifest>").getBytes(StandardCharsets.UTF_8);
	}

	private static byte[] zip(final String entry, final byte[] content) throws IOException {
		final var buffer = new ByteArrayOutputStream();
		try (var zip = new ZipOutputStream(buffer)) {
			zip.putNextEntry(new ZipEntry(entry));
			zip.write(content);
			zip.closeEntry();
		}
		return buffer.toByteArray();
	}

	private static Path downloadFolder(final String name) {
		return ResourcesPlugin.getWorkspace().getRoot().getLocation().toFile().toPath()
				.resolve(LibraryManager.PACKAGE_DOWNLOAD_DIRECTORY).resolve(name + "-1.1.0");
	}
}
