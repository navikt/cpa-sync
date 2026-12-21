package no.nav.emottak.cpa.nfs

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.UserInfo
import no.nav.emottak.utils.environment.getEnvVar
import java.io.File
import java.io.InputStream
import java.util.Vector

class NFSConnector(
    jSch: JSch = JSch()
) : AutoCloseable {

    private val privateKeyFile = "/var/run/secrets/privatekey"
    private val publicKeyFile = "/var/run/secrets/publickey"
    private val usernameMount = "/var/run/secrets/nfsusername"
    private val passphraseMount = "/var/run/secrets/passphrase"
    private val passphrase = String(File(passphraseMount).readBytes())
    private val username = String(File(usernameMount).readBytes())
    private val host = getEnvVar("NFS_HOST", "10.183.32.98")
    private val port = getEnvVar("NFS_PORT", "22").toInt()
    private val outboundCpa = "/outbound/cpa"
    private val channelType = "sftp"
    private val connectTimeoutMillis = getEnvVar("NFS_CONNECT_TIMEOUT_MILLIS", "30000").toInt()
    private val socketTimeoutMillis = getEnvVar("NFS_SOCKET_TIMEOUT_MILLIS", "60000").toInt()
    private val jsch: JSch = jSch
    private val session: Session
    private val sftpChannel: ChannelSftp

    init {
        val knownHosts = Thread.currentThread().getContextClassLoader().getResourceAsStream("known_hosts")
        jsch.setKnownHosts(knownHosts)
        jsch.addIdentity(privateKeyFile, publicKeyFile, passphrase.toByteArray())
        session = jsch.getSession(username, host, port)
        session.userInfo = DummyUserInfo()
        session.timeout = socketTimeoutMillis
        session.connect(connectTimeoutMillis)

        sftpChannel = session.openChannel(channelType) as ChannelSftp
        sftpChannel.connect(connectTimeoutMillis)
        sftpChannel.cd(outboundCpa)
    }

    fun folder(): Vector<ChannelSftp.LsEntry> =
        sftpChannel.ls(outboundCpa) as Vector<ChannelSftp.LsEntry>

    fun file(filename: String): InputStream = sftpChannel.get(outboundCpa + "/" + filename)

    fun save(filename: String, bytes: InputStream) {
        sftpChannel.put(bytes, outboundCpa + "/" + filename)
        bytes.close()
    }

    fun setLastModified(filename: String, epochSeconds: Int) {
        sftpChannel.setMtime(outboundCpa + "/" + filename, epochSeconds)
    }

    fun rename(from: String, to: String) {
        // Assume we just overwrite (and are allowed to) if tofile already exists
        sftpChannel.rename(outboundCpa + "/" + from, outboundCpa + "/" + to)
    }

    fun exists(filename: String): Boolean {
        try {
            sftpChannel.stat(outboundCpa + "/" + filename)
            return true
        } catch (e: Exception) {
            return false
        }
    }

    fun filesMatchingName(query: String): Vector<ChannelSftp.LsEntry> {
        try {
            return sftpChannel.ls(outboundCpa + "/" + query) as Vector<ChannelSftp.LsEntry>
        } catch (e: Exception) {
            return Vector<ChannelSftp.LsEntry>()
        }
    }

    suspend fun copy(from: String, to: String) {
        // Assume we just overwrite (and are allowed to) if tofile already exists
        val inputStream = file(from)
        save(to, inputStream)
    }

    override fun close() {
        sftpChannel.disconnect()
        session.disconnect()
    }
}

class DummyUserInfo : UserInfo {
    override fun getPassword(): String? {
        return passwd
    }

    override fun promptYesNo(str: String): Boolean {
        return true
    }

    var passwd: String? = null
    override fun getPassphrase(): String? {
        return null
    }

    override fun promptPassphrase(message: String): Boolean {
        return true
    }

    override fun promptPassword(message: String): Boolean {
        return true
    }

    override fun showMessage(message: String) {}
}
