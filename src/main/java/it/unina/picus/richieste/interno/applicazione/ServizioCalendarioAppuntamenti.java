package it.unina.picus.richieste.interno.applicazione;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.richieste.api.CalendarioAppuntamentiApi;
import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Modalita;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Parte;
import it.unina.picus.richieste.api.RichiesteApi.AccordoADistanza;
import it.unina.picus.richieste.api.RichiesteApi.AccordoInPresenza;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.interno.dominio.PropostaAppuntamento;
import it.unina.picus.richieste.interno.dominio.ProposteRepository;
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta;
import it.unina.picus.richieste.interno.dominio.RichiestaDiMisura;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.shared.OraDiRoma;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Calendario degli appuntamenti di operatori e OPT. Due letture con gli indici esistenti, gli accordi confermati e le
 * proposte correnti, più una per le richieste delle proposte; i nomi delle misure si leggono in blocco. Come
 * nell'archivio, restano fuori le richieste delle OPT con i dati oltre il periodo di conservazione (#42).
 */
@Service
@Transactional(readOnly = true)
public class ServizioCalendarioAppuntamenti implements CalendarioAppuntamentiApi {
    private static final Comparator<Appuntamento> ORDINE = Comparator.comparing(Appuntamento::dataOra)
            .thenComparing(Appuntamento::richiestaId);

    private final RichiestaRepository richieste;
    private final ProposteRepository proposte;
    private final ProiezioniRichiesta proiezioni;
    private final ConservazioneTitolari conservazione;
    private final Clock clock;

    /**
     * Crea il caso d'uso del calendario.
     *
     * @param richieste persistenza delle richieste
     * @param proposte persistenza delle proposte di appuntamento
     * @param catalogo nomi delle misure
     * @param conservazione OPT con i dati oltre il periodo di conservazione
     * @param clock istante della consultazione
     */
    public ServizioCalendarioAppuntamenti(RichiestaRepository richieste, ProposteRepository proposte,
            ConsultazioneCatalogoApi catalogo, ConservazioneTitolari conservazione, Clock clock) {
        this.richieste = richieste;
        this.proposte = proposte;
        this.proiezioni = new ProiezioniRichiesta(catalogo);
        this.conservazione = conservazione;
        this.clock = clock;
    }

    @Override
    public List<Appuntamento> appuntamenti(IdentitaAutenticata attore, LocalDate dal, LocalDate al) {
        RegoleAccessoRichiesta.verificaErogatore(attore);
        verificaPeriodo(dal, al);
        Instant inizio = dal.atStartOfDay(OraDiRoma.FUSO).toInstant();
        Instant fine = al.plusDays(1).atStartOfDay(OraDiRoma.FUSO).toInstant();
        UUID account = attore.accountId();
        Predicate<RichiestaDiMisura> conservata = conservate(conservazione.datiScadutiFinoA(clock.instant()));

        List<RichiestaDiMisura> confermate = richieste.confermateConAppuntamento(account, inizio, fine).stream()
                .filter(conservata).toList();
        List<PropostaAppuntamento> correnti = proposte.correntiDellErogatore(account, inizio, fine);
        // Tra le due letture la richiesta può essere stata confermata o riassegnata: resta solo se è ancora in
        // programmazione con questo erogatore, e allora compare con l'accordo alla lettura successiva.
        Map<UUID, RichiestaDiMisura> inProgrammazione = correnti.isEmpty() ? Map.of()
                : richieste.cercaPerIds(correnti.stream().map(PropostaAppuntamento::richiestaId).toList()).stream()
                        .filter(r -> r.stato() == StatoRichiesta.IN_PROGRAMMAZIONE && account.equals(r.erogatoreId()))
                        .filter(conservata)
                        .collect(Collectors.toMap(RichiestaDiMisura::id, Function.identity()));
        Map<UUID, String> nomiMisure = nomiMisure(
                Stream.concat(confermate.stream(), inProgrammazione.values().stream()).toList());

        List<Appuntamento> appuntamenti = new ArrayList<>(confermate.size() + inProgrammazione.size());
        confermate.forEach(r -> appuntamenti.add(confermato(r, account, nomiMisure.get(r.id()))));
        correnti.stream().filter(p -> inProgrammazione.containsKey(p.richiestaId()))
                .forEach(p -> {
                    RichiestaDiMisura r = inProgrammazione.get(p.richiestaId());
                    appuntamenti.add(proposto(r, p, nomiMisure.get(r.id())));
                });
        appuntamenti.sort(ORDINE);
        return List.copyOf(appuntamenti);
    }

    /**
     * Stessa regola dell'archivio: di una OPT con i dati scaduti restano fuori le richieste inviate fino alla scadenza
     * compresa; quelle inviate dopo una riattivazione si vedono. Il filtro è in memoria perché il periodo è breve e
     * gli appuntamenti sono quelli di un solo account.
     */
    private static Predicate<RichiestaDiMisura> conservate(Map<UUID, Instant> datiScaduti) {
        return r -> {
            Instant scadutiFino = datiScaduti.get(r.titolareId());
            return scadutiFino == null || r.inviataIl().isAfter(scadutiFino);
        };
    }

    private static void verificaPeriodo(LocalDate dal, LocalDate al) {
        Map<String, String> errori = new HashMap<>();
        if (dal == null) {
            errori.put("dal", "Indica il primo giorno");
        }
        if (al == null) {
            errori.put("al", "Indica l'ultimo giorno");
        }
        if (dal != null && al != null) {
            if (al.isBefore(dal)) {
                errori.put("al", "La data finale precede quella iniziale");
            } else if (ChronoUnit.DAYS.between(dal, al) >= GIORNI_MASSIMI) {
                errori.put("al", "Il periodo supera i " + GIORNI_MASSIMI + " giorni");
            }
        }
        if (!errori.isEmpty()) {
            throw new DatiRichiestaNonValidiException(errori);
        }
    }

    private Map<UUID, String> nomiMisure(Collection<RichiestaDiMisura> elenco) {
        if (elenco.isEmpty()) {
            return Map.of();
        }
        return proiezioni.sintesi(List.copyOf(elenco)).stream()
                .collect(Collectors.toMap(RichiestaSintesi::id, RichiestaSintesi::nomeMisura, (a, b) -> a));
    }

    /**
     * Accordo confermato dal Banco. Se l'account è sia titolare sia erogatore conta come erogatore; il referente e
     * l'erogatore li vede solo la titolare, come nella pagina della richiesta.
     */
    private static Appuntamento confermato(RichiestaDiMisura r, UUID account, String nomeMisura) {
        boolean eroga = account.equals(r.erogatoreId());
        Ruolo ruolo = eroga ? Ruolo.EROGATORE : Ruolo.RICHIEDENTE;
        UUID erogatore = eroga ? null : r.erogatoreId();
        return switch (r.accordo()) {
            case AccordoInPresenza presenza -> new Appuntamento(r.id(), ruolo, Stato.CONFERMATO, presenza.dataOra(),
                    Modalita.IN_PRESENZA, r.misuraId(), nomeMisura, r.tipoDestinatario(), r.comuneCodice(),
                    presenza.luogo(), erogatore, eroga ? null : referente(presenza));
            case AccordoADistanza distanza -> new Appuntamento(r.id(), ruolo, Stato.CONFERMATO, distanza.dataOra(),
                    Modalita.A_DISTANZA, r.misuraId(), nomeMisura, r.tipoDestinatario(), r.comuneCodice(), null,
                    erogatore, null);
            case null -> throw new IllegalStateException("Richiesta confermata senza accordo");
        };
    }

    private static Referente referente(AccordoInPresenza presenza) {
        if (presenza.nomeReferente() == null && presenza.cognomeReferente() == null
                && presenza.telefonoReferente() == null) {
            return null;
        }
        return new Referente(presenza.nomeReferente(), presenza.cognomeReferente(), presenza.telefonoReferente());
    }

    /** Proposta corrente vista dall'erogatore: tocca a lui solo se l'ha inviata il Banco e non ha ancora risposto. */
    private static Appuntamento proposto(RichiestaDiMisura r, PropostaAppuntamento p, String nomeMisura) {
        Stato stato = !p.accettata() && p.autore() == Parte.BANCO ? Stato.PROPOSTA_DEL_BANCO : Stato.IN_ATTESA_DEL_BANCO;
        var dati = p.dati();
        return new Appuntamento(r.id(), Ruolo.EROGATORE, stato, dati.dataOra(), dati.modalita(), r.misuraId(),
                nomeMisura, r.tipoDestinatario(), r.comuneCodice(),
                dati.modalita() == Modalita.IN_PRESENZA ? dati.luogo() : null, null, null);
    }
}
