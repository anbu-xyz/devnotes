package uk.anbu.devnotes.controller

import spock.lang.Shared
import spock.lang.Specification
import uk.anbu.devnotes.TestTemplates

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.MGF1ParameterSpec
import java.security.spec.PSSParameterSpec

/** Signature checks for the algorithms the token tool accepts. */
class JwtSignatureSpec extends Specification {

    @Shared
    KeyPair rsa = KeyPairGenerator.getInstance("RSA").tap { initialize(2048) }.generateKeyPair()

    def controller = new JwtToolController(TestTemplates.ENGINE, new com.fasterxml.jackson.databind.ObjectMapper())

    private static String part(byte[] bytes) {
        Base64.urlEncoder.withoutPadding().encodeToString(bytes)
    }

    private static String unsigned(String alg) {
        def header = alg == null ? '{"typ":"JWT"}' : """{"alg":"${alg}"}"""
        part(header.bytes) + "." + part('{"sub":"a"}'.bytes)
    }

    private String pem() {
        "-----BEGIN PUBLIC KEY-----\n" + rsa.public.encoded.encodeBase64() + "\n-----END PUBLIC KEY-----"
    }

    private String check(String token, String key, String secret) {
        controller.parseJwt(token, key, secret).body
    }

    def "#alg signatures are checked against the public key"() {
        given:
        def input = unsigned(alg)
        def signature = Signature.getInstance("RSASSA-PSS")
        signature.setParameter(new PSSParameterSpec(hash, "MGF1", mgf, salt, 1))
        signature.initSign(rsa.private)
        signature.update(input.bytes)
        def token = input + "." + part(signature.sign())

        expect:
        check(token, pem(), null).contains("Signature is valid")
        check(input + "." + part(new byte[256]), pem(), null).contains("Signature is invalid")

        where:
        alg     | hash      | mgf                      | salt
        "PS256" | "SHA-256" | MGF1ParameterSpec.SHA256 | 32
        "PS384" | "SHA-384" | MGF1ParameterSpec.SHA384 | 48
        "PS512" | "SHA-512" | MGF1ParameterSpec.SHA512 | 64
    }

    def "#alg signatures are checked against the public key too"() {
        given:
        def input = unsigned(alg)
        def signature = Signature.getInstance(java)
        signature.initSign(rsa.private)
        signature.update(input.bytes)

        expect:
        check(input + "." + part(signature.sign()), pem(), null).contains("Signature is valid")

        where:
        alg     | java
        "RS384" | "SHA384withRSA"
        "RS512" | "SHA512withRSA"
    }

    def "a secret given as base64 is also tried decoded"() {
        given:
        def secret = "a secret of some length".bytes
        def input = unsigned("HS256")
        def mac = Mac.getInstance("HmacSHA256")
        mac.init(new SecretKeySpec(secret, "HmacSHA256"))

        expect:
        check(input + "." + part(mac.doFinal(input.bytes)), null, secret.encodeBase64().toString())
                .contains("secret decoded as base64")
    }

    def "what cannot be checked is explained: #alg #key #secret"() {
        given:
        def token = unsigned(alg) + "." + part("sig".bytes)

        expect:
        check(token, key, secret).contains(expected)

        where:
        alg      | key           | secret       || expected
        "RS256"  | null          | "s"          || "only supports HS256"
        null     | null          | "s"          || "only supports HS256"
        "HS999"  | null          | "s"          || "Unknown HS algorithm"
        "HS256"  | null          | "not base64!" || "Signature is invalid"
        "PS999"  | "bm90IGtleQ==" | null        || "jwt-validation-fail"
        null     | "bm90IGtleQ==" | null        || "jwt-validation-fail"
        "ES256"  | "%%%"          | null        || "jwt-validation-fail"
        "XX"     | "bm90IGtleQ==" | null        || "jwt-validation-fail"
    }
}
