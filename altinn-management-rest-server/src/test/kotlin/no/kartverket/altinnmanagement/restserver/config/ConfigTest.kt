package no.kartverket.altinnmanagement.restserver.config

import io.ktor.server.config.MapApplicationConfig
import no.kartverket.altinnmanagement.client.AltinnEnvironment
import no.kartverket.altinnmanagement.client.ResourceOwner
import no.kartverket.altinnmanagement.client.support.testJwk
import java.net.URI
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class ConfigTest {

    private val required = arrayOf(
        "server.port" to "9090",
        "altinn.environment" to "TT02",
        "altinn.organisationNumber" to "999999999",
        "altinn.orgCode" to "acme",
        "maskinporten.clientId" to "my-client",
        "maskinporten.clientJwk" to testJwk,
    )

    @Test
    fun `the port, the Altinn environment and the Maskinporten client are read from their keys`() {
        val config = AppConfig.load(MapApplicationConfig(*required))

        assertEquals(9090, config.port)
        assertEquals(AltinnEnvironmentSetting.TT02, config.altinnEnvironment)
        assertEquals("my-client", config.maskinportenClientId)
    }

    @Test
    fun `the owner is read from its organisation number and org code`() {
        val config = AppConfig.load(MapApplicationConfig(*required))

        assertEquals(ResourceOwner(organisationNumber = "999999999", orgCode = "acme"), config.owner)
    }

    @Test
    fun `the owner's organisation number and org code are required`() {
        for (key in listOf("altinn.organisationNumber", "altinn.orgCode")) {
            val e = assertFailsWith<IllegalStateException> {
                AppConfig.load(MapApplicationConfig(*required.filterNot { it.first == key }.toTypedArray()))
            }

            assertContains(e.message!!, key)
        }
    }

    @Test
    fun `an organisation number that is not 9 digits names the setting`() {
        val e = assertFailsWith<IllegalStateException> {
            MapApplicationConfig("n" to "99999999", "c" to "acme").owner("n", "c")
        }

        assertContains(e.message!!, "n must be an organisation number of 9 digits")
    }

    @Test
    fun `an org code with other characters than a-z and 0-9 names the setting`() {
        val e = assertFailsWith<IllegalStateException> {
            MapApplicationConfig("n" to "999999999", "c" to "Acme/x").owner("n", "c")
        }

        assertContains(e.message!!, "c must be an org code")
    }

    @Test
    fun `a key that is not an RSA private key names the setting, but not the key`() {
        val secret = """{"kty":"oct","k":"c2VjcmV0LXZhbHVl"}"""
        val e = assertFailsWith<IllegalStateException> {
            MapApplicationConfig("maskinporten.clientJwk" to secret).maskinportenKey("maskinporten.clientJwk")
        }

        assertContains(e.message!!, "maskinporten.clientJwk")
        assertFalse("c2VjcmV0LXZhbHVl" in e.message!!)
    }

    @Test
    fun `the Maskinporten client id is required`() {
        val e = assertFailsWith<IllegalStateException> {
            AppConfig.load(MapApplicationConfig(*required.filterNot { it.first == "maskinporten.clientId" }.toTypedArray()))
        }

        assertContains(e.message!!, "maskinporten.clientId")
    }

    @Test
    fun `a misspelled environment names the valid values`() {
        val e = assertFailsWith<IllegalStateException> {
            MapApplicationConfig("altinn.environment" to "tt02").enum<AltinnEnvironmentSetting>("altinn.environment")
        }

        assertContains(e.message!!, "altinn.environment")
        assertContains(e.message!!, "TT02, PROD, LOCAL")
    }

    @Test
    fun `a port that is not a port number names the setting`() {
        val e = assertFailsWith<IllegalStateException> { MapApplicationConfig("server.port" to "80a").port("server.port") }

        assertContains(e.message!!, "server.port")
    }

    @Test
    fun `the access log is on unless switched off`() {
        assertEquals(true, AppConfig.load(MapApplicationConfig(*required)).accessLog)
        assertEquals(false, AppConfig.load(MapApplicationConfig(*required, "accessLog.enabled" to "false")).accessLog)
    }

    @Test
    fun `the access log leaves out the health checks unless they are switched on`() {
        assertEquals(false, AppConfig.load(MapApplicationConfig(*required)).accessLogHealth)
        assertEquals(true, AppConfig.load(MapApplicationConfig(*required, "accessLog.healthEnabled" to "true")).accessLogHealth)
    }

    @Test
    fun `a flag must be true or false`() {
        val e = assertFailsWith<IllegalStateException> { MapApplicationConfig("flag" to "yes").boolean("flag", default = true) }

        assertContains(e.message!!, "must be true or false")
    }

    @Test
    fun `external filtering is off unless switched on, and then needs a URL`() {
        val off = AppConfig.load(MapApplicationConfig(*required, "externalFiltering.url" to "http://localhost:8090/filtering"))
        assertEquals(null, off.externalFilteringUrl)
        assertEquals(Duration.ZERO, off.externalFilteringCacheDuration)

        val on = AppConfig.load(
            MapApplicationConfig(*required, "externalFiltering.enabled" to "true", "externalFiltering.url" to "http://localhost:8090/filtering"),
        )
        assertEquals(URI("http://localhost:8090/filtering"), on.externalFilteringUrl)
        assertEquals(Duration.ofMinutes(1), on.externalFilteringCacheDuration)

        val e = assertFailsWith<IllegalStateException> {
            AppConfig.load(MapApplicationConfig(*required, "externalFiltering.enabled" to "true"))
        }
        assertContains(e.message!!, "externalFiltering.url")
    }

    @Test
    fun `seconds must be a whole number, 0 or more, and default when unset`() {
        assertEquals(Duration.ofSeconds(30), MapApplicationConfig("key" to "30").seconds("key", default = Duration.ZERO))
        assertEquals(Duration.ZERO, MapApplicationConfig("key" to "0").seconds("key", default = Duration.ofMinutes(1)))
        assertEquals(Duration.ofMinutes(1), MapApplicationConfig().seconds("key", default = Duration.ofMinutes(1)))
        for (raw in listOf("-1", "1.5", "1m")) {
            val e = assertFailsWith<IllegalStateException>(raw) { MapApplicationConfig("key" to raw).seconds("key", default = Duration.ZERO) }
            assertContains(e.message!!, "must be a whole number of seconds", message = raw)
        }
    }

    @Test
    fun `a URL must be http or https, with a host`() {
        for (raw in listOf("localhost:8080", "ftp://filtering.test", "https://", "not a url")) {
            val e = assertFailsWith<IllegalStateException>(raw) {
                MapApplicationConfig("externalFiltering.url" to raw).url("externalFiltering.url")
            }

            assertContains(e.message!!, "http or https URL", message = raw)
        }
    }

    @Test
    fun `a URL must not have a query or fragment`() {
        for (raw in listOf("https://filtering.test?x=1", "https://filtering.test#top")) {
            val e = assertFailsWith<IllegalStateException>(raw) {
                MapApplicationConfig("externalFiltering.url" to raw).url("externalFiltering.url")
            }

            assertContains(e.message!!, "query or fragment", message = raw)
        }
    }

    @Test
    fun `an http or https URL is accepted as it is`() {
        for (raw in listOf("http://localhost:8090/filtering", "https://filtering.test/v1/data/altinn", "HTTPS://filtering.test")) {
            assertEquals(URI(raw), MapApplicationConfig("externalFiltering.url" to raw).url("externalFiltering.url"))
        }
    }

    @Test
    fun `refuses a logback config path that is not a file`() {
        val e = assertFailsWith<IllegalStateException> {
            MapApplicationConfig("logback.configFile" to "/no/such/logback.xml").file("logback.configFile")
        }

        assertContains(e.message!!, "/no/such/logback.xml")
    }

    @Test
    fun `LOCAL is the mock API, and the other environments are the client's`() {
        assertEquals(URI("http://localhost:8090"), AltinnEnvironmentSetting.LOCAL.platformBaseUrl)
        assertEquals(AltinnEnvironment.TT02.platformBaseUrl, AltinnEnvironmentSetting.TT02.platformBaseUrl)
        assertEquals(AltinnEnvironment.PROD.maskinportenTokenUrl, AltinnEnvironmentSetting.PROD.maskinportenTokenUrl)
    }
}
