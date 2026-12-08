package it.unina.picus.comunicazioni.interno.dominio;

import it.unina.picus.comunicazioni.api.AvvisiAnnullamentoApi.DestinatarioMisura;
import it.unina.picus.comunicazioni.api.ElencoAnnullamentiApi.AvvisoAnnullamento;
import it.unina.picus.comunicazioni.api.ElencoAnnullamentiApi.ConteggiAnnullamenti;
import it.unina.picus.comunicazioni.api.ElencoAnnullamentiApi.FiltroAnnullamenti;
import it.unina.picus.shared.Paginazione;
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
}
