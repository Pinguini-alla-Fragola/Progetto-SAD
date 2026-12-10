package it.unina.picus.shared;

import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;

/**
 * Regole di autorizzazione HTTP di un modulo. Ogni modulo dichiara in un proprio componente quali ruoli possono
 * chiamare i suoi percorsi; {@code SecurityConfig} compone le regole di tutti i moduli senza conoscerne gli URL.
 *
 * <p>Per ogni richiesta vale la prima regola che corrisponde. Un modulo dichiara solo i propri percorsi, quindi le
 * regole di moduli diversi non si sovrappongono e l'ordine tra i moduli non conta; dentro un modulo le regole più
 * specifiche precedono quelle con caratteri jolly.</p>
 *
 * <p>I percorsi che il Banco usa solo con le impostazioni sbloccate (impostazioni, registro, passkey) si dichiarano qui
 * come gli altri, con le regole di {@link AccessiImpostazioniBanco} e prima delle regole per ruolo sugli stessi
 * percorsi: un nuovo percorso di impostazioni non richiede di modificare {@code SecurityConfig}.</p>
 */
public interface RegoleHttpModulo {

    /**
     * Aggiunge le regole del modulo a quelle della catena di sicurezza.
     *
     * @param regole regole di autorizzazione in costruzione
     */
    void applica(AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry regole);
}
