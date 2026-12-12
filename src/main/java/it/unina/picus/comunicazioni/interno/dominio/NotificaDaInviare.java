package it.unina.picus.comunicazioni.interno.dominio;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;

/**
 * Notifica appena registrata, presa dalla coda per l'invio ai dispositivi del destinatario. Porta i riferimenti per
 * aprirla e i dettagli che l'avviso mostra: mai dati degli assistiti né testi delle comunicazioni.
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
 * @param dettagli dettagli da mostrare nell'avviso, {@link Dettagli#NESSUNO} se non ce ne sono
 */
public record NotificaDaInviare(UUID id, UUID destinatarioId, TipoAvviso tipo, Instant registrataIl, boolean letta,
        UUID richiestaId, UUID contattoId, UUID comunicazioneId, Integer anno, Integer trimestre, Dettagli dettagli) {

    /**
     * Controlla i campi obbligatori.
     *
     * @throws NullPointerException se manca l'identificativo, il destinatario, il tipo, l'istante o i dettagli
     */
    public NotificaDaInviare {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(destinatarioId, "destinatarioId");
        Objects.requireNonNull(tipo, "tipo");
        Objects.requireNonNull(registrataIl, "registrataIl");
        Objects.requireNonNull(dettagli, "dettagli");
    }

    /**
     * Notifica senza dettagli da mostrare.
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
    public NotificaDaInviare(UUID id, UUID destinatarioId, TipoAvviso tipo, Instant registrataIl, boolean letta,
            UUID richiestaId, UUID contattoId, UUID comunicazioneId, Integer anno, Integer trimestre) {
        this(id, destinatarioId, tipo, registrataIl, letta, richiestaId, contattoId, comunicazioneId, anno, trimestre,
                Dettagli.NESSUNO);
    }

    /**
     * Dettagli della notifica che non riguardano persone: misura e comune della pratica, data dell'appuntamento e
     * numero degli allegati. Nessun nome, recapito, descrizione o motivo, e nessun oggetto della comunicazione: lo
     * scrive il Banco e può contenere dati personali.
     *
     * @param nomeMisura nome della misura registrato sull'avviso, o {@code null}: l'avviso sul telefono ne mostra solo
     *     l'etichetta fissa, se la misura è del progetto
     * @param comuneCodice comune della pratica, o {@code null}
     * @param appuntamentoIl appuntamento proposto, accettato, concordato o annullato, o {@code null}
     * @param allegati numero di allegati della comunicazione
     */
    public record Dettagli(String nomeMisura, String comuneCodice, Instant appuntamentoIl, int allegati) {

        /** Nessun dettaglio: l'avviso mostra solo il titolo del tipo. */
        public static final Dettagli NESSUNO = new Dettagli(null, null, null, 0);

        /**
         * Controlla il numero degli allegati.
         *
         * @throws IllegalArgumentException se gli allegati sono negativi
         */
        public Dettagli {
            if (allegati < 0) {
                throw new IllegalArgumentException("Allegati negativi");
            }
        }
    }
}
