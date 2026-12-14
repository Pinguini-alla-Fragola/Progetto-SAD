package it.unina.picus.agenti.interno.dominio;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Consenso dato da un account a un assistente: dura finché il token di rinnovo è valido, l'account non lo scollega e
 * non cambia password.
 *
 * @param id identificativo, lo stesso dell'autorizzazione OAuth e del claim {@code cid} dei token
 * @param accountId account che ha dato il consenso
 * @param ruolo ruolo dell'account al consenso
 * @param versioneCredenziali versione delle credenziali al consenso
 * @param clientId indirizzo del documento del client
 * @param clientNome nome del client mostrato nel consenso
 * @param ambiti ambiti concessi
 * @param creatoIl istante del consenso
 * @param ultimoUsoIl ultima chiamata dell'assistente, al minuto; {@code null} se non ha ancora chiamato
 * @param scadeIl scadenza del token di rinnovo
 * @param revocatoIl istante della revoca; {@code null} se attivo
 */
public record Collegamento(String id, UUID accountId, RuoloUtente ruolo, long versioneCredenziali, String clientId,
        String clientNome, Set<Ambito> ambiti, Instant creatoIl, Instant ultimoUsoIl, Instant scadeIl,
        Instant revocatoIl) {

    public Collegamento {
        ambiti = Set.copyOf(ambiti);
    }

    /**
     * @param istante momento della verifica
     * @return vero se non revocato e con il token di rinnovo non ancora scaduto
     */
    public boolean attivoIl(Instant istante) {
        return revocatoIl == null && (scadeIl == null || istante.isBefore(scadeIl));
    }

    /** {@return host del client, da mostrare accanto al nome} */
    public String clientHost() {
        return java.net.URI.create(clientId).getHost();
    }
}
