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
package org.eclipse.fordiac.ide.library.download;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpRequest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipFile;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.ecore.util.Diagnostician;
import org.eclipse.emf.ecore.xmi.XMLResource;
import org.eclipse.fordiac.ide.library.LibraryPackageId;
import org.eclipse.fordiac.ide.library.Messages;
import org.eclipse.fordiac.ide.library.download.DownloadResult.Status;
import org.eclipse.fordiac.ide.library.model.library.Manifest;
import org.eclipse.fordiac.ide.library.model.util.ManifestHelper;

import com.google.gson.JsonObject;

/**
 * Reads a static HTTP catalogue whose entries are relative package directories.
 * Each instance owns its catalogue and immutable authentication configuration.
 */
public final class HttpLibraryDownloader extends AbstractLibraryPackageDownloader {

	private static final String MANIFEST = "MANIFEST.MF"; //$NON-NLS-1$
	private static final int MAX_DIRECTORIES = 10000;
	private static final Map<String, Boolean> ACTIVE = new ConcurrentHashMap<>();
	private final String name;
	private final String address;
	private final HttpLibraryAuthentication authentication;
	private Map<String, LibraryPackageId> packages = Map.of();
	private PackageManifest expectedManifest;
	private URI expectedArchive;

	private record PackageManifest(LibraryPackageId id, String folderName, byte[] bytes) {
	}

	/** Creates a downloader for a configured source. */
	public HttpLibraryDownloader(final String name, final String address,
			final HttpLibraryAuthentication authentication) {
		this(name, address, authentication, LibraryPackageTransport.getDefault());
	}

	/** Creates a downloader with an explicitly supplied HTTP transport. */
	public HttpLibraryDownloader(final String name, final String address,
			final HttpLibraryAuthentication authentication, final LibraryPackageTransport transport) {
		super(transport);
		this.name = Objects.requireNonNull(name);
		this.address = Objects.requireNonNull(address);
		this.authentication = Objects.requireNonNull(authentication);
	}

	@Override
	public String getName() {
		return name;
	}

	@Override
	public boolean isActive() {
		return ACTIVE.getOrDefault(name + "\u0000" + address, Boolean.TRUE).booleanValue();
	}

	@Override
	public void setActive(final boolean active) {
		ACTIVE.put(name + "\u0000" + address, Boolean.valueOf(active));
	}

	@Override
	protected DownloadResult<URI> getBaseUri() {
		final DownloadResult<URI> base = toBaseUri(address);
		if (base.status() != Status.OK) {
			return base;
		}
		if (base.result().getRawQuery() != null || base.result().getRawFragment() != null) {
			return new DownloadResult<>(Status.CONFIG_ERROR, Messages.HttpLibrarySource_InvalidUrl);
		}
		if (authentication.requiresHttps() && !"https".equalsIgnoreCase(base.result().getScheme())) { //$NON-NLS-1$
			return new DownloadResult<>(Status.CONFIG_ERROR, Messages.HttpLibrarySource_RequiresHttps);
		}
		return base;
	}

	@Override
	protected void addCredentials(final HttpRequest.Builder request) {
		authentication.apply(request);
	}

	@Override
	protected List<CatalogueEntry> loadCatalogue(final IProgressMonitor monitor) throws IOException {
		final JsonObject index = getJson(resolve("index.json"), JsonObject.class, monitor).body(); //$NON-NLS-1$
		final var version = index.get("formatVersion"); //$NON-NLS-1$
		final var directories = index.get("libraries"); //$NON-NLS-1$
		if (version == null || !version.isJsonPrimitive() || !version.getAsJsonPrimitive().isNumber()
				|| !isVersionOne(version.getAsString()) || directories == null || !directories.isJsonArray()
				|| directories.getAsJsonArray().size() > MAX_DIRECTORIES) {
			throw new IOException(Messages.HttpLibrarySource_InvalidCatalogue);
		}
		final Map<String, LibraryPackageId> loaded = new LinkedHashMap<>();
		final var identities = new HashSet<LibraryPackageId>();
		final List<CatalogueEntry> entries = new ArrayList<>();
		for (final var element : directories.getAsJsonArray()) {
			if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
				throw new IOException(Messages.HttpLibrarySource_InvalidCatalogue);
			}
			final String directory = packageDirectory(element.getAsString());
			if (loaded.containsKey(directory)) {
				continue;
			}
			final LibraryPackageId id = readManifest(directory, monitor).id();
			if (!identities.add(id)) {
				throw new IOException(MessageFormat.format(Messages.HttpLibrarySource_DuplicatePackage, id));
			}
			loaded.put(directory, id);
			entries.add(new CatalogueEntry(id.symbolicName(), id.version().toString(), directory));
		}
		packages = Map.copyOf(loaded);
		return entries;
	}

	@Override
	protected URI getArchiveLocation(final String locator, final IProgressMonitor monitor) throws IOException {
		final String directory = packageDirectory(locator);
		expectedManifest = currentManifest(directory, monitor);
		expectedArchive = resolve(directory + expectedManifest.folderName() + ".zip"); //$NON-NLS-1$
		return expectedArchive;
	}

	@Override
	protected URI getManifestLocation(final String locator, final IProgressMonitor monitor) throws IOException {
		final String directory = packageDirectory(locator);
		expectedManifest = currentManifest(directory, monitor);
		expectedArchive = null;
		return resolve(directory + MANIFEST);
	}

	private PackageManifest currentManifest(final String directory, final IProgressMonitor monitor) throws IOException {
		final PackageManifest manifest = readManifest(directory, monitor);
		if (!manifest.id().equals(packages.get(directory))) {
			throw new IOException(MessageFormat.format(Messages.HttpLibrarySource_ChangedManifest, directory));
		}
		return manifest;
	}

	@Override
	protected void validateDownloadedFile(final URI location, final Path file, final IProgressMonitor monitor)
			throws IOException {
		if (!location.equals(expectedArchive)) {
			if (!Arrays.equals(expectedManifest.bytes(), Files.readAllBytes(file))) {
				throw new IOException(Messages.HttpLibrarySource_ManifestMismatch);
			}
			return;
		}
		final String root = expectedManifest.folderName() + '/';
		boolean foundManifest = false;
		final var names = new HashSet<String>();
		try (var zip = new ZipFile(file.toFile())) {
			final var entries = zip.entries();
			while (entries.hasMoreElements()) {
				if (monitor != null && monitor.isCanceled()) {
					throw new OperationCanceledException();
				}
				final var entry = entries.nextElement();
				final String entryName = entry.getName();
				if (!entryName.startsWith(root) || entryName.indexOf('\\') >= 0 || entryName.indexOf(':') >= 0
						|| entryName.chars().anyMatch(Character::isISOControl) || !names.add(entryName)
						|| Arrays.stream(entryName.split("/")) //$NON-NLS-1$
								.anyMatch(part -> part.isEmpty() || part.equals(".") || part.equals(".."))) { //$NON-NLS-1$ //$NON-NLS-2$
					throw new IOException(MessageFormat.format(Messages.HttpLibrarySource_InvalidArchive,
							entryName.replaceAll("\\p{Cntrl}", "?"), root)); //$NON-NLS-1$ //$NON-NLS-2$
				}
				if (entryName.equals(root + MANIFEST) && !entry.isDirectory()) {
					try (var input = zip.getInputStream(entry)) {
						if (!Arrays.equals(expectedManifest.bytes(),
								input.readNBytes(expectedManifest.bytes().length + 1))) {
							throw new IOException(Messages.HttpLibrarySource_ArchiveManifestMismatch);
						}
					}
					foundManifest = true;
				}
			}
		}
		if (!foundManifest) {
			throw new IOException(MessageFormat.format(Messages.HttpLibrarySource_MissingArchiveManifest, root));
		}
	}

	private static boolean isVersionOne(final String value) {
		try {
			return new BigDecimal(value).compareTo(BigDecimal.ONE) == 0;
		} catch (final NumberFormatException e) {
			return false;
		}
	}

	private String packageDirectory(final String value) throws IOException {
		try {
			final URI relative = URI.create(value);
			final String raw = relative.getRawPath();
			if (relative.isAbsolute() || relative.getRawAuthority() != null || relative.getRawQuery() != null
					|| relative.getRawFragment() != null || raw == null || raw.isEmpty() || raw.startsWith("/")) { //$NON-NLS-1$
				throw new IllegalArgumentException();
			}
			final String lower = raw.toLowerCase(Locale.ROOT);
			if (lower.contains("%2f") || lower.contains("%5c") || lower.contains("%25")) { //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
				throw new IllegalArgumentException();
			}
			for (final String segment : relative.getPath().replaceFirst("/$", "").split("/", -1)) { //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
				if (segment.isEmpty() || segment.equals(".") || segment.equals("..") //$NON-NLS-1$ //$NON-NLS-2$
						|| segment.indexOf('\\') >= 0 || segment.chars().anyMatch(Character::isISOControl)) {
					throw new IllegalArgumentException();
				}
			}
			return raw.endsWith("/") ? raw : raw + '/'; //$NON-NLS-1$
		} catch (final IllegalArgumentException e) {
			throw new IOException(Messages.HttpLibrarySource_InvalidDirectory, e);
		}
	}

	private PackageManifest readManifest(final String directory, final IProgressMonitor monitor) throws IOException {
		final URI location = resolve(directory + MANIFEST);
		final byte[] bytes = getMetadata(location, monitor);
		final XMLResource resource = ManifestHelper
				.createResource(org.eclipse.emf.common.util.URI.createURI(location.toString()));
		try {
			resource.load(new ByteArrayInputStream(bytes), null);
			if (resource.getContents().size() != 1
					|| !(resource.getContents().getFirst() instanceof final Manifest manifest)
					|| !ManifestHelper.isLibrary(manifest)
					|| Diagnostician.INSTANCE.validate(manifest).getSeverity() >= Diagnostic.ERROR
					|| manifest.getProduct() == null || manifest.getProduct().getVersionInfo() == null) {
				throw new IOException(Messages.HttpLibrarySource_InvalidManifest);
			}
			final LibraryPackageId id = LibraryPackageId
					.parse(manifest.getProduct().getSymbolicName(), manifest.getProduct().getVersionInfo().getVersion())
					.orElseThrow(() -> new IOException(Messages.HttpLibrarySource_InvalidManifest));
			return new PackageManifest(id,
					id.symbolicName() + '-' + manifest.getProduct().getVersionInfo().getVersion(), bytes);
		} catch (final IOException | RuntimeException e) {
			throw new IOException(MessageFormat.format(Messages.HttpLibrarySource_InvalidManifestAt, location), e);
		} finally {
			resource.unload();
		}
	}
}
