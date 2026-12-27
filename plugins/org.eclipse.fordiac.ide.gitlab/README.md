# GitLab endpoint storage

GitLab endpoint settings belong to the current workspace. Tokens are encrypted in
the GitLab plug-in state directory. Changing or removing endpoints does not modify
another workspace or delete credentials from the legacy shared keyring.

The workspace keyring uses the Eclipse password prompt instead of the native OS
password providers, whose secrets may be shared by several keyrings. When first
saving a token, choose a master password for this workspace. Enter it again when
unlocking the keyring in a later IDE session. Public endpoints without tokens do
not require a master password.

For headless Ant runs, pass `-eclipse.password <file>` to Eclipse. The file must
contain the workspace keyring password and should be readable only by its owner.
Tokens are not saved if encryption is unavailable.

Saving publishes a complete encrypted snapshot with an atomic file replacement.
A filesystem that does not support atomic replacement reports a save error and
keeps the previous configuration. This does not guarantee recovery from power loss.
