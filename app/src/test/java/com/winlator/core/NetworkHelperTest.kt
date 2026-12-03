package com.winlator.core

import com.winlator.core.envvars.EnvVars
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NetworkHelperTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun formatNetmaskKeepsThePrefixesWineAlreadyUnderstood() {
        assertEquals("255.0.0.0", NetworkHelper.formatNetmask(8))
        assertEquals("255.255.0.0", NetworkHelper.formatNetmask(16))
        assertEquals("255.255.255.0", NetworkHelper.formatNetmask(24))
        assertEquals("255.255.255.255", NetworkHelper.formatNetmask(32))
        assertEquals("ffff:ffff:ffff:ffff::", NetworkHelper.formatNetmask(64))
    }

    @Test
    fun formatNetmaskFillsCarrierPrefixes() {
        assertEquals("255.240.0.0", NetworkHelper.formatNetmask(12))
        assertEquals("255.255.240.0", NetworkHelper.formatNetmask(20))
        assertEquals("255.255.254.0", NetworkHelper.formatNetmask(23))
        assertEquals("ffff:ffff:ffff::", NetworkHelper.formatNetmask(48))
        assertEquals("ffff:ffff:ffff:ffff:ffff:ffff:ffff:ffff", NetworkHelper.formatNetmask(128))
    }

    @Test
    fun formatNetmaskRejectsAPrefixOutsideEitherFamily() {
        assertEquals("", NetworkHelper.formatNetmask(-1))
        assertEquals("", NetworkHelper.formatNetmask(129))
    }

    @Test
    fun guestInterfaceFlagsAdvertiseBroadcastAndMulticast() {
        val flags = NetworkHelper.GUEST_INTERFACE_FLAGS
        assertTrue(flags and android.system.OsConstants.IFF_UP != 0)
        assertTrue(flags and android.system.OsConstants.IFF_RUNNING != 0)
        assertTrue(flags and android.system.OsConstants.IFF_BROADCAST != 0)
        assertTrue(flags and android.system.OsConstants.IFF_MULTICAST != 0)
    }

    @Test
    fun hostsFileKeepsLoopbackAndRecordsTheLanAddressSeparately() {
        val hosts = NetworkHelper.hostsFile("10.0.0.8")
        assertTrue(hosts.contains("127.0.0.1\tlocalhost"))
        assertTrue(hosts.contains("::1\tlocalhost"))
        assertTrue(hosts.contains("10.0.0.8\tandroid"))
        assertFalse(hosts.contains("10.0.0.8\tlocalhost"))
    }

    @Test
    fun hostsFileWithoutALanAddressIsOnlyLoopback() {
        assertEquals("127.0.0.1\tlocalhost\n::1\tlocalhost\n", NetworkHelper.hostsFile(null))
        assertEquals("127.0.0.1\tlocalhost\n::1\tlocalhost\n", NetworkHelper.hostsFile("127.0.0.1"))
    }

    @Test
    fun resolvConfListsTheNetworkServersAndFallsBackWhenEmpty() {
        assertEquals(
            "nameserver 1.1.1.1\nnameserver 8.8.8.8\n",
            NetworkHelper.resolvConf(listOf("1.1.1.1", "8.8.8.8")),
        )
        assertEquals("nameserver 8.8.4.4\n", NetworkHelper.resolvConf(emptyList()))
    }

    @Test
    fun certificateBundlePrefersTheWineBundleThenTheDebianBundle() {
        val root = tmp.newFolder("rootfs")
        val wineBundle = File(root, "usr/etc/tls/cert.pem")
        wineBundle.parentFile!!.mkdirs()
        wineBundle.writeText("wine-cas")
        val debian = File(root, "etc/ssl/certs/ca-certificates.crt")
        debian.parentFile!!.mkdirs()
        debian.writeText("debian-cas")

        assertEquals(wineBundle, NetworkHelper.resolveCertificateBundle(root))

        wineBundle.delete()
        assertEquals(debian, NetworkHelper.resolveCertificateBundle(root))

        debian.writeText("")
        assertNull(NetworkHelper.resolveCertificateBundle(root))
    }

    @Test
    fun publishCertificateBundleSkipsAMissingFile() {
        val env = EnvVars()
        val root = tmp.newFolder("empty-rootfs")
        NetworkHelper.publishCertificateBundle(env, root, "NetworkHelperTest")
        assertEquals("", env.get("SSL_CERT_FILE"))
        assertEquals("", env.get("WINE_ADDITIONAL_CERTS_DIR"))
        assertEquals("", env.get("SSL_CERT_DIR"))
        assertEquals("", env.get("OPENSSL_CONF"))
    }

    @Test
    fun publishCertificateBundlePointsWineAtTheBundleThatExists() {
        val root = tmp.newFolder("glibc-rootfs")
        val bundle = File(root, "etc/ssl/certs/ca-certificates.crt")
        bundle.parentFile!!.mkdirs()
        bundle.writeText("cas")
        val env = EnvVars()
        NetworkHelper.publishCertificateBundle(env, root, "NetworkHelperTest")
        assertEquals(bundle.absolutePath, env.get("SSL_CERT_FILE"))
        assertEquals(bundle.absolutePath, env.get("WINE_ADDITIONAL_CERTS_DIR"))
        assertEquals(bundle.parentFile!!.absolutePath, env.get("SSL_CERT_DIR"))
        assertEquals("", env.get("OPENSSL_CONF"))
    }
}
