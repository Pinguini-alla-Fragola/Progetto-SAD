package it.unina.picus.rendicontazione;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;

import java.util.UUID;
import java.util.function.Consumer;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.nimbusds.jwt.JWTClaimsSet;

/**
 * PICUS simulato con WireMock: pubblica il JWKS su {@code /interno/jwks.json} e firma token utente come il gateway.
 */
public final class PicusFinto {

    private final WireMockServer server;
    private final TokenUtenteDiProva token = new TokenUtenteDiProva();

    private PicusFinto() {
        this.server = new WireMockServer(wireMockConfig().dynamicPort());
        server.start();
        server.stubFor(get(urlEqualTo("/interno/jwks.json")).willReturn(aResponse()
            .withHeader("Content-Type", "application/json")
            .withBody(token.jwks().toString())));
    }

    /**
     * Avvia PICUS simulato su una porta libera; resta acceso fino alla fine della JVM delle prove.
     *
     * @return server avviato
     */
    public static PicusFinto avvia() {
        return new PicusFinto();
    }

    /**
     * Indirizzo base, da passare in {@code rendicontazione.picus-url}.
     *
     * @return indirizzo http
     */
    public String indirizzo() {
        return server.baseUrl();
    }

    /**
     * Token utente valido.
     *
     * @param account account dell'utente
     * @param ruolo ruolo
     * @return JWT
     */
    public String token(UUID account, String ruolo) {
        return token.token(account, ruolo);
    }

    /**
     * Token utente con dichiarazioni modificate.
     *
     * @param account account dell'utente
     * @param ruolo ruolo
     * @param modifica modifica delle dichiarazioni
     * @return JWT
     */
    public String token(UUID account, String ruolo, Consumer<JWTClaimsSet.Builder> modifica) {
        return token.token(account, ruolo, modifica);
    }

    /**
     * Token con firma estranea.
     *
     * @param account account dell'utente
     * @param ruolo ruolo
     * @return JWT
     */
    public String tokenConChiaveAltrui(UUID account, String ruolo) {
        return token.tokenConChiaveAltrui(account, ruolo);
    }
}
