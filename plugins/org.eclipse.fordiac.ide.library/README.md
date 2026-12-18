# Static HTTP library sources

An HTTP source serves a catalogue, XML manifests and library ZIP files from a
configured base URL. No GitLab API is required. Public sources support HTTP and
HTTPS. Sources using Basic authentication require HTTPS.

## Source configuration

Open **Preferences > 4diac IDE > Library > HTTP Library Sources**. Add a unique
name and a base URL, for example `https://libraries.example.com/4diac/engineering/`.
For a protected source, select **HTTP Basic authentication** and enter the user
name and password. Apply the changes before opening or refreshing the online
library catalogue. Edit and Remove change only the current workspace.

Credentials are encrypted with Equinox secure storage in the workspace's library
plug-in state directory. The password dialog may ask for a secure-storage master
password. This store selects the Eclipse password provider rather than creating
an OS-wide native keyring secret; an explicit Eclipse `-eclipse.password` file is
also supported. A protected configuration is not saved if encryption is
unavailable. Save failures keep the previous configuration.

A provider lookup creates fresh downloaders from the saved configuration. Each
downloader caches only its own catalogue, so a lookup after changing credentials
does not reuse another user's catalogue. Source activation is shared between
instances for the IDE session.

## Catalogue

The IDE requests `index.json` relative to the base URL:

```json
{
  "formatVersion": 1,
  "libraries": [
    "motorcontrol/1.0.0",
    "motorcontrol/1.1.0",
    "sensors/2.0.0"
  ]
}
```

Each entry names a directory containing `MANIFEST.MF`. Paths are relative to the
base URL; absolute URLs, parent/current-directory segments, empty segments,
queries and fragments are rejected. A trailing slash is optional. The catalogue
may be empty, but must contain the numeric `formatVersion` and a `libraries`
array. Repeated directory entries are ignored. Two different directories must
not declare the same symbolic name and version. A catalogue is limited to 10,000
directories and the downloader's metadata size limit.

## Manifest and archive

For each directory, the IDE loads `MANIFEST.MF` and validates it against the
library model before offering the package. This is the XML library manifest,
not a Java JAR manifest. It declares the symbolic name, numeric version and
optional dependencies. Missing, inaccessible or invalid manifests stop the
lookup with an error; they do not cause a ZIP request.

For a manifest declaring `motorcontrol` and `1.1.0`, the resources are:

```text
motorcontrol/1.1.0/
├── MANIFEST.MF
└── motorcontrol-1.1.0.zip
```

The directory name in the catalogue need not match the symbolic name or version.
The ZIP filename is derived from the values in the manifest, including its
version spelling (`1.1` means `motorcontrol-1.1.zip`). Version selection uses
Eclipse's numeric version comparison, so `1.1` and `1.1.0` identify the same
version.

Before requesting a ZIP, the IDE reloads and validates the manifest. If the
package identity changed since discovery, the request fails and the catalogue
must be refreshed. The ZIP must contain a single root directory named
`{symbolicName}-{version}/`. Its `MANIFEST.MF` must be byte-for-byte identical to
the downloaded manifest. The remaining contents must follow the normal 4diac
library layout, including `typelib/` for installation. Invalid archives cannot
replace an existing completed download.

## Authentication and access control

Basic credentials use UTF-8 and are sent only to the configured HTTPS origin
(scheme, host and port). Redirects to another origin receive no credentials.
HTTPS-to-HTTP redirects are rejected. The common downloader also applies its
redirect count, timeout, cancellation and response-size limits.

Authentication is independent of the catalogue format. Another authentication
method can implement `HttpLibraryAuthentication` without changing resource paths.
The preferences page currently configures public access and Basic authentication.

The server must enforce permissions on **every** catalogue, manifest and archive
request, including direct URLs. For example, an Engineering source can list both
`motorcontrol` and `sensors`, while a separate Service source lists only `sensors`.
Service credentials must also be denied direct access to Engineering resources.
A server can instead return a user-specific catalogue at one base URL; those
responses should use `Cache-Control: private`.

| Response | Meaning |
| --- | --- |
| `200` | Return the requested resource. |
| `401` | Credentials are missing or invalid; send a Basic `WWW-Authenticate` challenge. |
| `403` | The authenticated user lacks permission. |
| `404` | The resource is missing, or the server hides its existence. |

A denied catalogue is an error, not an empty result. The IDE includes the HTTP
status and resource location in authentication, access and missing-file errors.

## Tests

`HttpLibraryDownloaderTest` uses local HTTP and HTTPS servers for catalogue and
manifest validation, archive checks, group permissions, credential changes and
redirects. The HTTPS client trusts only the checked-in localhost test certificate;
normal TLS certificate and hostname checks remain enabled.
`HttpLibrarySourceStoreTest` covers encrypted storage, workspace isolation,
removal, failed writes and provider discovery. Run them with the library test
bundle through the repository's Maven/Tycho build.
