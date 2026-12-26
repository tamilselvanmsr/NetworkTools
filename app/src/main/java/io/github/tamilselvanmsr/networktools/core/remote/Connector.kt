package io.github.tamilselvanmsr.networktools.core.remote

/** Opens what a [Remote] describes. The calls block, and may throw [UntrustedServer] or [LoginRefused]. */
object Connector {
    fun files(remote: Remote, ask: AskPerson = { _, _ -> null }): FileSpace = when (remote.kind) {
        RemoteKind.SMB -> SmbFiles(remote)
        RemoteKind.FTP -> FtpClient(remote)
        RemoteKind.WEBDAV -> WebDavClient(remote)
        RemoteKind.SFTP, RemoteKind.SSH -> SshLogin(remote, ask = ask).let { login ->
            try {
                SftpFiles(login)
            } catch (error: Exception) {
                login.close()
                throw error
            }
        }
        RemoteKind.TELNET -> throw IllegalArgumentException("Telnet has no files")
    }

    /** @return the terminal, and what the other side runs on, where it says so */
    fun shell(remote: Remote, columns: Int, rows: Int, ask: AskPerson = { _, _ -> null }): Pair<Shell, String> {
        if (remote.kind == RemoteKind.TELNET) return TelnetClient(remote, columns, rows) to ""
        val login = SshLogin(remote, ask = ask)
        try {
            val shell = login.shell(columns, rows)
            return object : Shell by shell {
                override fun close() {
                    shell.close()
                    login.close()
                }
            } to login.software
        } catch (error: Exception) {
            login.close()
            throw error
        }
    }
}
