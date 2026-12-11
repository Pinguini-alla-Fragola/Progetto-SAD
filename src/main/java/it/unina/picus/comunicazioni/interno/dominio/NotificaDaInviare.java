package it.unina.picus.comunicazioni.interno.dominio;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;

/**
 * Notifica appena registrata, presa dalla coda per l'invio ai dispositivi del destinatario. Porta solo riferimenti:
 * mai dati degli assistiti né testi delle comunicazioni.
 *
 * @param id notifica
 * @param destinatarioId account destinatario
 * @param tipo tipo dell'avviso
 * @param registrataIl istante della registrazione
 * @param letta vero se il destinatario l'ha già letta
 * @param richiestaId pratica, o {@code null}
 * @param contattoId contatto di disponibilità, o {@code null}
 * @param comunicazioneId comunicazione o promemoria, o {@code null}
 * @param anno anno delle schede complete, o {@code null}
 * @param trimestre trimestre delle schede complete, o {@code null}
 */
public record NotificaDaInviare(UUID id, UUID destinatarioId, TipoAvviso tipo, Instant registrataIl, boolean letta,
        UUID richiestaId, UUID contattoId, UUID comunicazioneId, Integer anno, Integer trimestre) {

    public NotificaDaInviare {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(destinatarioId, "destinatarioId");
        Objects.requireNonNull(tipo, "tipo");
        Objects.requireNonNull(registrataIl, "registrataIl");
    }
}
