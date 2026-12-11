/*******************************************************************************
 * Copyright (c) 2026 Primetals Technologies Austria GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Michael Oberlehner - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.gitlab.preferences;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.preferences.DefaultScope;
import org.eclipse.core.runtime.preferences.IEclipsePreferences;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.equinox.security.storage.ISecurePreferences;
import org.eclipse.equinox.security.storage.SecurePreferencesFactory;
import org.eclipse.equinox.security.storage.StorageException;
import org.eclipse.fordiac.ide.gitlab.Messages;
import org.osgi.framework.FrameworkUtil;
import org.osgi.service.prefs.BackingStoreException;
import org.osgi.service.prefs.Preferences;

/**
 * Loads and saves workspace-local GitLab endpoints. Tokens remain encrypted in
 * Equinox Secure Storage. The shared keyring is read only when migrating older
 * endpoint configurations.
 */
public final class GitLabEndpointsStore {

	private static final String ENDPOINTS_NODE = "endpoints"; //$NON-NLS-1$
	private static final String URL_KEY = "url"; //$NON-NLS-1$
	private static final String TOKEN_KEY = "token"; //$NON-NLS-1$
	private static final String LEGACY_ENDPOINT_NAME = "Legacy"; //$NON-NLS-1$

	private static WorkspaceGitLabEndpoints workspaceStorage;

	private GitLabEndpointsStore() {
	}

	private static WorkspaceGitLabEndpoints getWorkspaceStorage() throws IOException {
		if (workspaceStorage == null) {
			final var location = Platform.getStateLocation(FrameworkUtil.getBundle(GitLabEndpointsStore.class));
			workspaceStorage = WorkspaceGitLabEndpoints.open(location.append("gitlab-endpoints").toFile().toPath(), //$NON-NLS-1$
					Map.of());
		}
		return workspaceStorage;
	}

	public static synchronized List<GitLabEndpoint> loadEndpoints() {
		try {
			return loadEndpoints(InstanceScope.INSTANCE.getNode(PreferenceConstants.P_GITLAB_PREFERENCE_ID),
					getWorkspaceStorage(), GitLabEndpointsStore::getSecureEndpointsRoot);
		} catch (final IOException | StorageException | BackingStoreException e) {
			throw new IllegalStateException(Messages.GitLabEndpointsStore_load_failed, e);
		}
	}

	static List<GitLabEndpoint> loadEndpoints(final IEclipsePreferences prefs, final WorkspaceGitLabEndpoints storage,
			final Supplier<ISecurePreferences> legacyStorage)
			throws IOException, StorageException, BackingStoreException {
		if (!storage.isInitialized()) {
			final List<GitLabEndpoint> endpoints = migrateOldEndpoints(prefs,
					loadStoredEndpoints(prefs, legacyStorage));
			storage.save(endpoints);
		} else if (!prefs.get(PreferenceConstants.P_GITLAB_TOKEN, "").isBlank() //$NON-NLS-1$
				&& !getLegacyUrl(prefs).isBlank()) {
			final List<GitLabEndpoint> stored = storage.load();
			final List<GitLabEndpoint> migrated = migrateOldEndpoints(prefs, stored);
			if (!migrated.equals(stored)) {
				storage.save(migrated);
			}
		}
		removeLegacyPreferences(prefs);
		return storage.load();
	}

	private static List<GitLabEndpoint> loadStoredEndpoints(final IEclipsePreferences prefs,
			final Supplier<ISecurePreferences> legacyStorage) throws BackingStoreException, StorageException {
		final Preferences endpointsRoot = prefs.node(ENDPOINTS_NODE);
		final List<GitLabEndpoint> result = new ArrayList<>();

		final String[] children = endpointsRoot.childrenNames();
		Arrays.sort(children, String.CASE_INSENSITIVE_ORDER);
		for (final String endpointName : children) {
			if (!GitLabEndpoint.isValidName(endpointName)) {
				continue;
			}
			final Preferences endpointNode = endpointsRoot.node(endpointName);
			final String url = endpointNode.get(URL_KEY, ""); //$NON-NLS-1$
			final ISecurePreferences secure = legacyStorage.get();
			final String token = secure != null && secure.nodeExists(endpointName)
					? secure.node(endpointName).get(TOKEN_KEY, "") //$NON-NLS-1$
					: ""; //$NON-NLS-1$
			final GitLabEndpoint endpoint = new GitLabEndpoint(endpointName, url, token);
			if (!endpoint.name().isBlank() && !endpoint.url().isBlank()) {
				result.add(endpoint);
			}
		}

		return result;
	}

	public static synchronized void saveEndpoints(final List<GitLabEndpoint> endpoints) {
		try {
			getWorkspaceStorage().save(normalizeEndpoints(endpoints));
		} catch (final IOException | StorageException e) {
			throw new IllegalStateException(Messages.GitLabEndpointsStore_save_failed, e);
		}
	}

	private static List<GitLabEndpoint> normalizeEndpoints(final List<GitLabEndpoint> endpoints) {
		if (endpoints == null || endpoints.isEmpty()) {
			return List.of();
		}
		final List<GitLabEndpoint> normalized = new ArrayList<>();
		for (final GitLabEndpoint endpoint : endpoints) {
			if (endpoint != null && endpoint.isValid()) {
				normalized.add(new GitLabEndpoint(endpoint.name(), endpoint.url(), endpoint.token()));
			}
		}
		return normalized;
	}

	public static synchronized void removeToken(final String endpointName) {
		if (!GitLabEndpoint.isValidName(endpointName)) {
			return;
		}
		final List<GitLabEndpoint> endpoints = loadEndpoints().stream()
				.map(endpoint -> endpoint.name().equals(endpointName)
						? new GitLabEndpoint(endpoint.name(), endpoint.url(), "") //$NON-NLS-1$
						: endpoint)
				.toList();
		try {
			getWorkspaceStorage().save(endpoints);
		} catch (final IOException | StorageException e) {
			throw new IllegalStateException(Messages.GitLabEndpointsStore_save_failed, e);
		}
	}

	protected static synchronized List<GitLabEndpoint> migrateOldEndpoints(final IEclipsePreferences prefs) {
		try {
			return loadEndpoints(prefs, getWorkspaceStorage(), GitLabEndpointsStore::getSecureEndpointsRoot);
		} catch (final IOException | StorageException | BackingStoreException e) {
			throw new IllegalStateException(Messages.GitLabEndpointsStore_load_failed, e);
		}
	}

	private static List<GitLabEndpoint> migrateOldEndpoints(final IEclipsePreferences prefs,
			final List<GitLabEndpoint> storedEndpoints) {
		final List<GitLabEndpoint> result = new ArrayList<>(storedEndpoints);
		final String legacyUrl = getLegacyUrl(prefs);
		final String legacyToken = prefs.get(PreferenceConstants.P_GITLAB_TOKEN, ""); //$NON-NLS-1$
		if (legacyUrl.isBlank()) {
			return result;
		}

		final String endpointName;
		final GitLabEndpoint matchingEndpoint = findMatchingEndpoint(result, legacyUrl, legacyToken);
		if (matchingEndpoint != null) {
			if (legacyToken.isBlank() || !matchingEndpoint.token().isBlank()) {
				return result;
			}
			endpointName = matchingEndpoint.name();
		} else {
			endpointName = findLegacyEndpointName(result);
		}

		final GitLabEndpoint migrated = new GitLabEndpoint(endpointName, legacyUrl, legacyToken);
		addOrReplaceEndpoint(result, migrated);
		return result;
	}

	private static String getLegacyUrl(final IEclipsePreferences prefs) {
		final String defaultUrl = DefaultScope.INSTANCE.getNode(PreferenceConstants.P_GITLAB_PREFERENCE_ID)
				.get(PreferenceConstants.P_GITLAB_URL, ""); //$NON-NLS-1$
		return prefs.get(PreferenceConstants.P_GITLAB_URL, defaultUrl);
	}

	private static GitLabEndpoint findMatchingEndpoint(final List<GitLabEndpoint> endpoints, final String legacyUrl,
			final String legacyToken) {
		return endpoints.stream().filter(endpoint -> endpoint.url().equals(legacyUrl)).filter(
				endpoint -> legacyToken.isBlank() || endpoint.token().isBlank() || endpoint.token().equals(legacyToken))
				.findFirst().orElse(null);
	}

	private static void removeLegacyPreferences(final IEclipsePreferences prefs) throws BackingStoreException {
		if (getLegacyUrl(prefs).isBlank()) {
			return;
		}
		if (prefs.get(PreferenceConstants.P_GITLAB_URL, null) == null
				&& prefs.get(PreferenceConstants.P_GITLAB_TOKEN, null) == null) {
			return;
		}
		final String url = prefs.get(PreferenceConstants.P_GITLAB_URL, null);
		final String token = prefs.get(PreferenceConstants.P_GITLAB_TOKEN, null);
		prefs.remove(PreferenceConstants.P_GITLAB_URL);
		prefs.remove(PreferenceConstants.P_GITLAB_TOKEN);
		try {
			prefs.flush();
		} catch (final BackingStoreException e) {
			if (url != null) {
				prefs.put(PreferenceConstants.P_GITLAB_URL, url);
			}
			if (token != null) {
				prefs.put(PreferenceConstants.P_GITLAB_TOKEN, token);
			}
			throw e;
		}
	}

	private static String findLegacyEndpointName(final List<GitLabEndpoint> endpoints) {
		for (int suffix = 0; suffix < Integer.MAX_VALUE; suffix++) {
			final String candidate = suffix == 0 ? LEGACY_ENDPOINT_NAME : LEGACY_ENDPOINT_NAME + suffix;
			if (findEndpoint(endpoints, candidate) == null) {
				return candidate;
			}
		}
		throw new IllegalStateException("No name available for the migrated GitLab endpoint"); //$NON-NLS-1$
	}

	private static GitLabEndpoint findEndpoint(final List<GitLabEndpoint> endpoints, final String name) {
		return endpoints.stream().filter(endpoint -> endpoint.name().equals(name)).findFirst().orElse(null);
	}

	private static void addOrReplaceEndpoint(final List<GitLabEndpoint> endpoints, final GitLabEndpoint endpoint) {
		final GitLabEndpoint existing = findEndpoint(endpoints, endpoint.name());
		if (existing != null) {
			endpoints.set(endpoints.indexOf(existing), endpoint);
		} else {
			endpoints.add(endpoint);
		}
	}

	private static ISecurePreferences getSecureEndpointsRoot() {
		return getSecureEndpointsRoot(SecurePreferencesFactory.getDefault());
	}

	static ISecurePreferences getSecureEndpointsRoot(final ISecurePreferences root) {
		if (root == null) {
			throw new IllegalStateException(Messages.GitLabEndpointsStore_load_failed);
		}
		final String path = PreferenceConstants.P_GITLAB_PREFERENCE_ID + "/" + ENDPOINTS_NODE; //$NON-NLS-1$
		return root.nodeExists(path) ? root.node(path) : null;
	}
}
