package it.unina.picus.comunicazioni.interno.dominio;

import it.unina.picus.comunicazioni.api.AvvisiAnnullamentoApi.DestinatarioMisura;
import it.unina.picus.shared.Paginazione;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Lettura degli avvisi di annullamento di un account con i riferimenti conservati nell'avviso: ogni parola cercata
 * deve comparire nella misura, nel comune, nella OPT richiedente o nel destinatario della richiesta annullata.
 */
public interface ArchivioAnnullamenti {

    /**
     * Conta gli avvisi che rispettano le parole cercate, in tutto e per voce del filtro.
     *
     * @param destinatarioId account destinatario
     * @param parole corrispondenze di ogni parola cercata
     * @return conteggi delle voci del filtro
     */
    ConteggiAnnullamenti conta(UUID destinatarioId, List<ParolaCercata> parole);

    /**
     * Legge una pagina degli avvisi, dal più recente, con l'identificativo come spareggio.
     *
     * @param destinatarioId account destinatario
     * @param parole corrispondenze di ogni parola cercata
     * @param filtro voce del filtro, {@code null} per tutti
     * @param pagina pagina da leggere
     * @return avvisi della pagina
     */
    List<AvvisoAnnullamento> pagina(UUID destinatarioId, List<ParolaCercata> parole, FiltroAnnullamenti filtro,
            Paginazione pagina);

    /**
     * Una parola cercata e ciò che la contiene fuori dall'avviso: i comuni e le OPT si cercano per nome nei loro moduli.
     *
     * @param parola parola cercata nel nome della misura
     * @param comuni codici dei comuni il cui nome contiene la parola
     * @param opt OPT il cui nome contiene la parola, vuoto se chi cerca non le vede
     * @param destinatari destinatari la cui etichetta contiene la parola
     */
    record ParolaCercata(String parola, Set<String> comuni, Set<UUID> opt, Set<DestinatarioMisura> destinatari) {
        public ParolaCercata {
            comuni = Set.copyOf(comuni);
            opt = Set.copyOf(opt);
            destinatari = Set.copyOf(destinatari);
        }
    }

    /** Voci del filtro dell'elenco. */
    enum FiltroAnnullamenti {
        /** Avvisi non ancora aperti. */
        DA_LEGGERE,
        /** Richieste annullate quando avevano già un appuntamento concordato. */
        APPUNTAMENTO_PERSO
    }

    /**
     * Riga dell'elenco, con i riferimenti conservati nell'avviso.
     *
     * @param id identificativo dell'avviso, lo stesso della notifica
     * @param richiestaId richiesta annullata
     * @param nomeMisura nome della misura richiesta
     * @param comuneCodice codice del comune della richiesta
     * @param destinatario persona o nucleo
     * @param inviataIl istante di invio della richiesta
     * @param appuntamentoIl appuntamento saltato, {@code null} se non c'era
     * @param registratoIl istante dell'annullamento, quando l'avviso è arrivato
     * @param lettaIl istante della prima apertura, {@code null} se da leggere
     */
    record AvvisoAnnullamento(UUID id, UUID richiestaId, String nomeMisura, String comuneCodice,
            DestinatarioMisura destinatario, Instant inviataIl, Instant appuntamentoIl, Instant registratoIl,
            Instant lettaIl) {}

    /**
     * Quanti avvisi trova la ricerca, in tutto e per voce del filtro.
     *
     * @param tutti avvisi che rispettano le parole cercate
     * @param daLeggere di questi, quelli non ancora aperti
     * @param appuntamentoPerso di questi, quelli con un appuntamento saltato
     */
    record ConteggiAnnullamenti(long tutti, long daLeggere, long appuntamentoPerso) {

        /**
         * Avvisi della voce del filtro, il totale della pagina.
         *
         * @param filtro voce scelta, {@code null} per tutti
         * @return conteggio della voce
         */
        public long di(FiltroAnnullamenti filtro) {
            if (filtro == null) {
                return tutti;
            }
            return switch (filtro) {
                case DA_LEGGERE -> daLeggere;
                case APPUNTAMENTO_PERSO -> appuntamentoPerso;
            };
        }
    }
}
