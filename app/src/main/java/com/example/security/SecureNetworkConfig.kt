package com.example.security

import okhttp3.CertificatePinner
import okhttp3.ConnectionSpec
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.io.IOException

/**
 * Production network hardening for all OkHttp clients in JH Music:
 * 1. Enforces HTTPS-only requests via a runtime interceptor (rejects any cleartext http:// URL).
 * 2. Restricts TLS negotiation to [ConnectionSpec.MODERN_TLS] (TLS 1.2 & TLS 1.3 only).
 * 3. Applies [CertificatePinner] anchored to long-lived Root CA SPKI SHA-256 hashes (with backup
 *    pins) for Google/YouTube APIs and GitHub update endpoints to defeat rogue MitM proxy CAs
 *    without breaking short-lived leaf certificate rotations.
 */
object SecureNetworkConfig {

    // Verified Google Trust Services Root CA SPKI SHA-256 pins (valid through 2036)
    private const val PIN_GTS_ROOT_R1 = "sha256/hxqRlPTu1bMS/0DITB1SSu0vd4u/8l8TjPgfaAp63Gc="
    private const val PIN_GTS_ROOT_R2 = "sha256/Vfd95BwDeSQo+NUYxVEEIlvkOlWY2SalKK1lPhzOx78="
    private const val PIN_GTS_ROOT_R4 = "sha256/mEflZT5enoR1FuXLgYYGqnVEoZvmf9c2bVBpiOjYQ0c="

    // Verified GitHub / Fastly Root CA SPKI SHA-256 pins (DigiCert G1/G2 + USERTrust RSA/ECC + Sectigo E46/R46)
    private const val PIN_DIGICERT_GLOBAL_ROOT_G1 = "sha256/r/mIkG3eEpVdm+u/ko/cwxzOMo1bk4TyHIlByibiA5E="
    private const val PIN_DIGICERT_GLOBAL_ROOT_G2 = "sha256/i7WTqTvh0OioIruIfFR4kMPnBqrS2rdiVPl/s2uC/CY="
    private const val PIN_USERTRUST_RSA = "sha256/x4QzPSC810K5/cMjb05Qm4k3Bw5zBn4lTdO/nEW/Td4="
    private const val PIN_USERTRUST_ECC = "sha256/ICGRfpgmOUXIWcQ/HXPLQTkFPEFAoDyjvH7ohhQpjjs="
    private const val PIN_SECTIGO_ROOT_E46 = "sha256/sLtWN0aFYfW7n6EtgBeEpjOlcnBdNPMrZDRF36iwBNE="
    private const val PIN_SECTIGO_ROOT_R46 = "sha256/DouBi77vs4G+Ib/BogbTFzmEYq0QSFDUSgVCaZcI09Q="

    val certificatePinner: CertificatePinner by lazy {
        CertificatePinner.Builder()
            // Google Drive API, YouTube InnerTube & Music APIs
            .add("www.googleapis.com", PIN_GTS_ROOT_R1, PIN_GTS_ROOT_R2, PIN_GTS_ROOT_R4)
            .add("youtubei.googleapis.com", PIN_GTS_ROOT_R1, PIN_GTS_ROOT_R2, PIN_GTS_ROOT_R4)
            .add("music.youtube.com", PIN_GTS_ROOT_R1, PIN_GTS_ROOT_R2, PIN_GTS_ROOT_R4)
            .add("www.youtube.com", PIN_GTS_ROOT_R1, PIN_GTS_ROOT_R2, PIN_GTS_ROOT_R4)
            // GitHub update manifest & releases API
            .add(
                "raw.githubusercontent.com",
                PIN_DIGICERT_GLOBAL_ROOT_G1,
                PIN_DIGICERT_GLOBAL_ROOT_G2,
                PIN_USERTRUST_RSA,
                PIN_USERTRUST_ECC,
                PIN_SECTIGO_ROOT_E46,
                PIN_SECTIGO_ROOT_R46,
            )
            .add(
                "api.github.com",
                PIN_DIGICERT_GLOBAL_ROOT_G1,
                PIN_DIGICERT_GLOBAL_ROOT_G2,
                PIN_USERTRUST_RSA,
                PIN_USERTRUST_ECC,
                PIN_SECTIGO_ROOT_E46,
                PIN_SECTIGO_ROOT_R46,
            )
            .add(
                "github.com",
                PIN_DIGICERT_GLOBAL_ROOT_G1,
                PIN_DIGICERT_GLOBAL_ROOT_G2,
                PIN_USERTRUST_RSA,
                PIN_USERTRUST_ECC,
                PIN_SECTIGO_ROOT_E46,
                PIN_SECTIGO_ROOT_R46,
            )
            .build()
    }

    private val httpsOnlyInterceptor = Interceptor { chain ->
        val request = chain.request()
        if (!request.url.isHttps) {
            throw IOException("Blocked insecure cleartext HTTP request to host: ${request.url.host}")
        }
        chain.proceed(request)
    }

    fun applyHardening(builder: OkHttpClient.Builder): OkHttpClient.Builder {
        return builder
            .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS))
            .certificatePinner(certificatePinner)
            .addInterceptor(httpsOnlyInterceptor)
    }
}
