package it.unina.picus.registro.interno.applicazione;

import java.time.Instant;
import java.util.UUID;

import it.unina.picus.registro.interno.dominio.EsitoOperazione;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Voce del registro come la vede il Banco.
 *
 * @param id identificativo progressivo della voce
 * @param istante istante dell'operazione
 * @param operazione codice dell'operazione
 * @param esito esito dell'operazione
 * @param accountId account che l'ha eseguita; {@code null} se non noto
 * @param nomeAccount nome visualizzato dell'account; {@code null} se non noto
 * @param ruolo ruolo dell'account; {@code null} se non noto
 * @param indirizzoIp indirizzo IP del client; {@code null} se non disponibile
 * @param risorsa identificativo della risorsa coinvolta; {@code null} se non indicato
 */
public record VoceConsultata(long id, Instant istante, String operazione, EsitoOperazione esito, UUID accountId,
        String nomeAccount, RuoloUtente ruolo, String indirizzoIp, String risorsa) {
}
