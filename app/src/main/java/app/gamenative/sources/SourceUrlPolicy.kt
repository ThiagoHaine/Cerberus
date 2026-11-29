package app.gamenative.sources

import java.net.Inet4Address
import java.net.InetAddress
import java.net.URI
import java.util.Locale

/**
 * Recusa URLs que não sejam http(s) público. Usado no download do documento
 * da fonte e em cada redirecionamento, para um link externo não alcançar
 * loopback, link-local, rede privada ou o serviço de metadados.
 */
internal object SourceUrlPolicy {
    fun check(
        raw: String,
        resolver: (String) -> List<InetAddress> = { host -> InetAddress.getAllByName(host).toList() },
    ) {
        val uri = try {
            URI(raw.trim())
        } catch (_: Exception) {
            throw SourceException.InvalidSchema("URL is invalid")
        }
        val scheme = uri.scheme?.lowercase(Locale.US)
        if (scheme != "http" && scheme != "https") {
            throw SourceException.Blocked(scheme ?: raw)
        }
        if (!uri.rawUserInfo.isNullOrEmpty()) {
            throw SourceException.Blocked(uri.host ?: raw)
        }
        val host = uri.host?.trim()?.trim('[', ']')?.lowercase(Locale.US).orEmpty()
        if (host.isEmpty() || isBlockedHostName(host)) {
            throw SourceException.Blocked(host.ifEmpty { raw })
        }
        val addresses = try {
            resolver(host)
        } catch (blocked: SourceException) {
            throw blocked
        } catch (failure: Exception) {
            throw SourceException.Network(failure)
        }
        if (addresses.isEmpty() || addresses.any(::isBlockedAddress)) {
            throw SourceException.Blocked(host)
        }
    }

    private fun isBlockedHostName(host: String): Boolean {
        return host == "localhost" ||
            host.endsWith(".localhost") ||
            host.endsWith(".local") ||
            host == "0.0.0.0" ||
            host == "::" ||
            host == "::1" ||
            host == "metadata.google.internal"
    }

    internal fun isBlockedAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress ||
            address.isLoopbackAddress ||
            address.isLinkLocalAddress ||
            address.isSiteLocalAddress ||
            address.isMulticastAddress
        ) {
            return true
        }
        val literal = address.hostAddress?.lowercase(Locale.US).orEmpty()
        if (literal == "0.0.0.0" || literal == "::" || literal == "0:0:0:0:0:0:0:0") return true
        if (address is Inet4Address) {
            val bytes = address.address
            val first = bytes[0].toInt() and 0xff
            val second = bytes[1].toInt() and 0xff
            if (first == 0) return true
            if (first == 100 && second in 64..127) return true
        }
        return false
    }
}
