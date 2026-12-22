package it.unina.picus.utenze.interno.applicazione;

import java.text.Collator;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.RicercaTestuale;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RiferimentiCatalogo;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import it.unina.picus.utenze.interno.applicazione.AmministrazioneUtenze.AccountAmministrativo;
import it.unina.picus.utenze.interno.applicazione.AmministrazioneUtenze.Creazione;
import it.unina.picus.utenze.interno.applicazione.AmministrazioneUtenze.Invito;
import it.unina.picus.utenze.interno.applicazione.AmministrazioneUtenze.RevocaAccount;
import it.unina.picus.utenze.interno.dominio.FinestraRipristino;
import it.unina.picus.utenze.interno.dominio.ReferenteOpt;
import it.unina.picus.utenze.interno.dominio.RegoleAccessoUtenze;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.AccountRepository.ConservazioneAccount;
import it.unina.picus.utenze.interno.persistenza.ElencoAccountJpa;
import it.unina.picus.utenze.interno.persistenza.ElencoAccountJpa.FiltroAccount;
import it.unina.picus.utenze.interno.persistenza.ElencoAccountJpa.ParolaAccount;
import it.unina.picus.utenze.interno.persistenza.ElencoAccountJpa.RigaAccount;

/**
 * Legge l'elenco degli account del Banco una pagina alla volta. Ogni parola cercata deve comparire fra i campi
 * mostrati nella riga; il nome del comune si cerca nel Catalogo.
 */
@Service
@Transactional(readOnly = true)
class ServizioElencoAccountBanco implements ElencoAccountBanco {

    /** Gli account del Banco non compaiono nell'elenco. */
    private static final Set<RuoloUtente> RUOLI_ELENCATI = EnumSet.of(RuoloUtente.OPT, RuoloUtente.OPERATORE);
    /** Etichette di ruolo e stato scritte nell'elenco della dashboard. */
    private static final Map<RuoloUtente, String> ETICHETTE_RUOLO =
            Map.of(RuoloUtente.OPT, "OPT", RuoloUtente.OPERATORE, "Operatore");
    private static final Map<StatoUtenza, String> ETICHETTE_STATO = Map.of(StatoUtenza.ATTIVO, "Attivo",
            StatoUtenza.IN_ATTESA_DI_ATTIVAZIONE, "Da attivare", StatoUtenza.REVOCATO, "Revocato");

    private final ElencoAccountJpa elenco;
    private final AccountRepository accounts;
    private final RiferimentiCatalogo catalogo;
    private final FinestraRipristino finestra;
    private final Clock clock;

    ServizioElencoAccountBanco(ElencoAccountJpa elenco, AccountRepository accounts, RiferimentiCatalogo catalogo,
            FinestraRipristino finestra, Clock clock) {
        this.elenco = elenco;
        this.accounts = accounts;
        this.catalogo = catalogo;
        this.finestra = finestra;
        this.clock = clock;
    }

    @Override
    public Pagina<AccountAmministrativo> cerca(IdentitaAutenticata attore, RicercaAccount ricerca) {
        RegoleAccessoUtenze.verificaBanco(attore);
        Set<RuoloUtente> ruoli = ricerca.ruolo() == null ? RUOLI_ELENCATI : Set.of(ricerca.ruolo());
        List<ParolaAccount> parole = RicercaTestuale.termini(ricerca.testo()).stream().map(this::parola).toList();
        Instant ora = Instant.now(clock);
        FiltroAccount filtro = new FiltroAccount(ruoli, ricerca.stato(), parole,
                parole.isEmpty() ? Set.of() : conservazioneFinita(ora));
        return Pagina.letta(elenco.cerca(filtro, ricerca.pagina()), ricerca.pagina(), () -> elenco.conta(filtro))
                .map(riga -> account(riga, ora));
    }

    /**
     * Account revocati oltre la conservazione (#42): i dati che hanno curato nel profilo, cioè il referente di un'OPT e
     * i comuni di lavoro di un operatore, non si mostrano e non si cercano più. Chi è stato riattivato non c'è: la riattivazione li ha già
     * cancellati.
     */
    private Set<UUID> conservazioneFinita(Instant ora) {
        return accounts.findConservazioni().stream()
                .filter(account -> account.getRevocatoIl() != null
                        && !finestra.datiConservati(account.getRevocatoIl(), ora))
                .map(ConservazioneAccount::getId)
                .collect(Collectors.toUnmodifiableSet());
    }

    /** Una parola trova anche il comune per nome e le etichette di ruolo e stato che l'elenco mostra. */
    private ParolaAccount parola(String parola) {
        return new ParolaAccount(parola, catalogo.cercaComuniPerNome(parola),
                corrispondenti(ETICHETTE_RUOLO, parola), corrispondenti(ETICHETTE_STATO, parola));
    }

    private static <T> Set<T> corrispondenti(Map<T, String> etichette, String parola) {
        return etichette.entrySet().stream()
                .filter(voce -> RicercaTestuale.contieneParola(voce.getValue(), parola))
                .map(Map.Entry::getKey)
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public Map<StatoUtenza, Long> contaPerStato(IdentitaAutenticata attore) {
        RegoleAccessoUtenze.verificaBanco(attore);
        return Map.copyOf(elenco.contaPerStato(RUOLI_ELENCATI));
    }

    @Override
    public Map<UUID, List<String>> altriComuni(IdentitaAutenticata attore, Set<UUID> accountIds) {
        RegoleAccessoUtenze.verificaBanco(attore);
        if (accountIds.isEmpty()) {
            return Map.of();
        }
        Set<UUID> scaduti = conservazioneFinita(Instant.now(clock));
        Set<UUID> conservati = accountIds.stream().filter(id -> !scaduti.contains(id))
                .collect(Collectors.toUnmodifiableSet());
        if (conservati.isEmpty()) {
            return Map.of();
        }
        Map<UUID, List<String>> codici = elenco.altriComuni(conservati);
        if (codici.isEmpty()) {
            return Map.of();
        }
        Map<String, String> nomi = catalogo.nomiComuni(codici.values().stream().flatMap(List::stream)
                .collect(Collectors.toSet()));
        Collator ordine = Collator.getInstance(Locale.ITALIAN);
        return codici.entrySet().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getKey,
                voce -> voce.getValue().stream().map(codice -> nomi.getOrDefault(codice, codice))
                        .sorted(ordine).toList()));
    }

    @Override
    public Set<UUID> omonimi(IdentitaAutenticata attore, Set<UUID> accountIds) {
        RegoleAccessoUtenze.verificaBanco(attore);
        return elenco.omonimi(accountIds);
    }

    private AccountAmministrativo account(RigaAccount riga, Instant ora) {
        RevocaAccount revoca = riga.stato() == StatoUtenza.REVOCATO
                ? RevocaAccount.di(riga.revocatoIl(), finestra, ora) : null;
        boolean conservato = revoca == null || revoca.profiloConservato();
        ReferenteOpt referente = !conservato || riga.referenteNome() == null ? null
                : new ReferenteOpt(riga.referenteNome(), riga.referenteCognome(), riga.referenteTelefono());
        Invito invito = riga.invitoInviatoIl() == null ? null
                : new Invito(riga.invitoInviatoIl(), riga.invitoScadenza());
        return new AccountAmministrativo(riga.id(), riga.nome(), riga.email(), riga.riferimento(),
                riga.comuneCodice(), riga.ruolo(), riga.stato(), referente, revoca,
                new Creazione(riga.creatoIl(), riga.autore()), invito);
    }
}
