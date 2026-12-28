/*******************************************************************************
 * Copyright (c) 2024 Primetals Technologies Austria GmbH, Osoft e.U., MSR Software GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Patrick Aigner
 *     - initial API and implementation and/or initial documentation
 *   Michael Oberlehner
 *     - report manifests with an invalid dependency range
 *     - messages of the common library package downloader
 *   Andrii Kozhushko
 *     - messages for reading manifests from archives
 *     - messages for manifests that cannot be downloaded or read
 *******************************************************************************/
package org.eclipse.fordiac.ide.library;

import org.eclipse.osgi.util.NLS;

@SuppressWarnings("squid:S3008") // tell sonar the java naming convention does not make sense for this class
public class Messages extends NLS {
	private static final String BUNDLE_NAME = "plugin"; //$NON-NLS-1$

	public static String AddLibraryDependency_Change_Title;

	public static String DeleteLibraryParticipant_Name;
	public static String DeleteLibraryParticipant_Change_Title;
	public static String DeleteLibraryParticipant_Block_Delete;

	public static String ErrorMarkerLibNotAvailable;
	public static String ErrorMarkerStandardLibNotAvailable;
	public static String ErrorMarkerVersionRangeEmpty;

	public static String ImportFailedOnLinkCreation;

	public static String LibraryManager_BrokenLink;

	public static String LibraryBuilder_CleaningLibrary;

	public static String LibraryBuilder_LibraryBuild;

	public static String LibraryBuilder_ResolveProjectDependencies;

	// Library Change
	public static String LibraryChange_Downgrade;
	public static String LibraryChange_Select;
	public static String LibraryChange_Remove;
	public static String LibraryChange_Update;

	public static String LibraryChange_Downgrade_fullText;
	public static String LibraryChange_Remove_fullText;
	public static String LibraryChange_Update_fullText;
	public static String LibraryChange_Add_fullText;
	public static String LibraryChange_NotAvailable;
	public static String LibraryChange_NotInstalled;
	public static String LibraryChange_ImportFailedRestored;
	public static String LibraryChange_ImportFailedUnlinked;
	public static String LibraryChange_ImportFailedIncomplete;
	public static String LibraryChange_ImportFailedNotRemoved;
	public static String LibraryChange_LinkedTwice;

	public static String LibraryExporter_ErrorAssets;
	public static String LibraryExporter_ExportingLibrary;
	public static String LibraryExporter_ExportingTypes;
	public static String LibraryExporter_ErrorFile;
	public static String LibraryExporter_MissingTypeHashAttribute;

	public static String LibraryManager_ArchiveReplacesLibrary;

	public static String LibraryManager_BuildingDependencyGraph;

	public static String LibraryManager_ChekForLibraryChanges;

	public static String LibraryManager_CheckLinks;

	public static String LibraryManager_DownloadJobName;

	public static String LibraryManager_FindingPreferredLibraryVersion;

	public static String LibraryManager_LibraryDownload;

	public static String LibraryManager_RemovingUnnecessaryLinks;

	public static String LibraryManager_ResolvingDependency;

	public static String LibraryManager_ResolvingLibraryDependencies;

	public static String LibraryManager_SetStandardLibrariesReadOnly;

	public static String LibraryManager_UnresolvableDependencies;

	public static String LibraryManager_UnexpectedArchive;
	public static String LibraryManager_UnexpectedDependencies;
	public static String LibraryManager_NoDependencies;

	public static String LibraryManager_UnresolvedDependency;

	public static String LibraryManager_UpdateLibraryPackage;

	public static String LibraryPackageDownloader_EmptyFile;
	public static String LibraryPackageDownloader_Forbidden;
	public static String LibraryPackageDownloader_InvalidBaseUri;
	public static String LibraryPackageDownloader_InvalidCredentials;
	public static String LibraryPackageDownloader_InvalidEntry;
	public static String LibraryPackageDownloader_InvalidFileName;
	public static String LibraryPackageDownloader_InvalidLocation;
	public static String LibraryPackageDownloader_InvalidRedirect;
	public static String LibraryPackageDownloader_InvalidResponse;
	public static String LibraryPackageDownloader_LibraryNotFound;
	public static String LibraryPackageDownloader_ManifestNotFound;
	public static String LibraryPackageDownloader_NotFound;
	public static String LibraryPackageDownloader_ProxyAuthenticationRequired;
	public static String LibraryPackageDownloader_ReadTimeout;
	public static String LibraryPackageDownloader_RequestError;
	public static String LibraryPackageDownloader_RequestFailed;
	public static String LibraryPackageDownloader_ResponseTooLarge;
	public static String LibraryPackageDownloader_ServerError;
	public static String LibraryPackageDownloader_TooManyRedirects;
	public static String LibraryPackageDownloader_TooManyRequests;
	public static String LibraryPackageDownloader_TooManyRequestsRetryAfter;
	public static String LibraryPackageDownloader_TransportError;
	public static String LibraryPackageDownloader_Unauthorized;
	public static String LibraryPackageDownloader_UnencryptedRedirect;
	public static String LibraryPackageDownloader_VersionNotFound;

	public static String LibraryPackageDownloaderProvider_DiscoveryStatus;
	public static String LibraryPackageDownloaderProvider_SourceError;
	public static String LibraryPackageDownloaderProvider_UnknownElement;

	public static String OnlineLibraryProvider_ArchiveAmbiguousManifest;
	public static String OnlineLibraryProvider_ArchiveDamaged;
	public static String OnlineLibraryProvider_ArchiveDownloadFailed;
	public static String OnlineLibraryProvider_ArchiveInvalidDependency;
	public static String OnlineLibraryProvider_ArchiveInvalidManifest;
	public static String OnlineLibraryProvider_ArchiveManifestOfOtherLibrary;
	public static String OnlineLibraryProvider_ArchiveManifestOutsideLibraryFolder;
	public static String OnlineLibraryProvider_ArchivesNotRead;
	public static String OnlineLibraryProvider_ArchiveTooLarge;
	public static String OnlineLibraryProvider_ArchiveUnsafeEntryName;
	public static String OnlineLibraryProvider_ArchiveWithoutManifest;
	public static String OnlineLibraryProvider_InvalidDependencyName;
	public static String OnlineLibraryProvider_InvalidDependencyRange;
	public static String OnlineLibraryProvider_InvalidLibraryName;
	public static String OnlineLibraryProvider_ManifestDownloadFailed;
	public static String OnlineLibraryProvider_ManifestOfOtherLibrary;
	public static String OnlineLibraryProvider_ManifestsNotFound;
	public static String OnlineLibraryProvider_ManifestTooLarge;
	public static String OnlineLibraryProvider_ManifestUnreadable;
	public static String OnlineLibraryProvider_MissingDependencyName;
	public static String OnlineLibraryProvider_MissingDependencyRange;
	public static String OnlineLibraryProvider_NoLibrarySource;
	public static String OnlineLibraryProvider_NotAZipArchive;

	public static String DownloadNullResult;
	public static String DownloadUnexpectedError;

	static {
		// initialize resource bundle
		NLS.initializeMessages(BUNDLE_NAME, Messages.class);
	}

	private Messages() {
		// empty private constructor
	}
}
