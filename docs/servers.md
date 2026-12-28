# Servers, terminals and files

[← Back to the overview](../README.md)

The second page keeps the servers you have saved, those found on your network, open terminals and running transfers.

| Part | What it does |
|---|---|
| **Files** | Browses SMB shares, FTP (also over TLS), SFTP and WebDAV: open, download, upload, share, rename, delete, whole folders too. Transfers go on in the background and show progress, speed and time left. |
| **Terminal** | SSH and Telnet with colours, full-screen programs, extra keys and several sessions. Logs in with a password, a key or one-time codes. |
| **Servers nearby** | Finds SMB, FTP, SFTP, WebDAV, SSH and Telnet servers on your network. |
| **Terminal on this phone** | A shell on the phone itself, with the rights of this app. |
| **SSH server** | Lets a computer on the same network log in to this phone: a shell, commands, and files over SFTP. With a password, with keys, or both. |
| **FTP server** | Offers a folder of this phone to computers on the same network, read-only unless you allow changes, with TLS if you like. |
| **SSH keys** | Makes Ed25519, ECDSA and RSA keys, or takes in yours. Shares the public key, puts it on a server for you, and keeps the private one encrypted. |

## Working with servers

- The app suggests addresses while you type: servers it has found, devices on your network, and what you used before. You can
  also paste a link such as `sftp://me@nas:2222/media` or `\\nas\media`.
- Saved passwords and private keys are encrypted with a key in the phone's security hardware. They are left out of
  backups. You can also save a server without its password.
- The first time you connect to an SSH server, or to one with a certificate that nobody vouches for, the app shows the
  fingerprint and asks. It warns if the key ever changes.
- Private keys can be in OpenSSH, PEM or PuTTY form, with or without a passphrase.
- *Default login* fills in the user name and the password of every new server.
- Before a download, the app asks where to save it: in *Download/Network Tools* or in a folder of your choice. Tick *Always
  save here, without asking* to be asked no more. The default is at the bottom of the **Servers** page.
- SMB means versions 2 and 3. The first version is unsafe, and the app does not speak it.
- The FTP and the SSH server turn away whoever comes over mobile data. Without TLS, FTP passwords and files can be read on
  the way.
- Whoever logs in to the SSH server can do what this app can: read its files, the shared storage if you have allowed that,
  and use the network. The app makes up a password for it. Six wrong ones lock an address out for a minute.
- To log in without a password, turn on one of your keys on the server's page and share its private half with your
  computer, or put the computer's own key on the phone: `ssh-copy-id -p 8022 phone@<address>`.
- The shell is the one that Android brings along, with its usual small commands. There is no root and no package manager.
