package it.unina.picus.utenze.web;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.shared.Pagina;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RiferimentiCatalogo;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import it.unina.picus.utenze.interno.applicazione.AmministrazioneUtenze.AccountAmministrativo;
import it.unina.picus.utenze.interno.applicazione.ElencoAccountBanco;

/**
 * Elenco Account del Banco, una pagina alla volta: la scheda Account lo legge all'apertura e dopo ogni creazione,
 * importazione, revoca o reinvio. Ricerca e filtri valgono su tutti gli account; un parametro non ammesso riceve
 * {@code 400} sul suo campo.
 */
@RestController
@RequestMapping(value = "/api/utenze/account", produces = MediaType.APPLICATION_JSON_VALUE)
class AccountBancoController {

    private final ElencoAccountBanco elenco;
    private final RiferimentiCatalogo catalogo;

    AccountBancoController(ElencoAccountBanco elenco, RiferimentiCatalogo catalogo) {
        this.elenco = elenco;
        this.catalogo = catalogo;
    }

    /**
     * Legge una pagina di account di OPT e operatori, con i conteggi per stato di tutti gli account.
     *
     * @param attore identità verificata del Banco di coordinamento
     * @param testo parole cercate in nome, email, codice struttura, tipologia, comune, ruolo e stato; facoltativo
     * @param ruolo {@code OPT} o {@code OPERATORE}; facoltativo
     * @param stato stato degli account; facoltativo
     * @param pagina numero della pagina, da zero; facoltativo
     * @param dimensione voci per pagina, da 1 a 100; facoltativo
     * @return pagina di account con i conteggi per stato
     */
    @GetMapping
    PaginaAccountJson elenca(IdentitaAutenticata attore, @RequestParam(required = false) String testo,
            @RequestParam(required = false) String ruolo, @RequestParam(required = false) String stato,
            @RequestParam(required = false) String pagina, @RequestParam(required = false) String dimensione) {
        Pagina<AccountAmministrativo> letta = elenco.cerca(attore,
                ParametriAccount.leggi(testo, ruolo, stato, pagina, dimensione));
        Set<UUID> ids = letta.elementi().stream().map(AccountAmministrativo::id).collect(Collectors.toSet());
        Set<UUID> operatori = letta.elementi().stream().filter(account -> account.ruolo() == RuoloUtente.OPERATORE)
                .map(AccountAmministrativo::id).collect(Collectors.toSet());
        Map<UUID, List<String>> altriComuni = elenco.altriComuni(attore, operatori);
        Set<UUID> omonimi = elenco.omonimi(attore, ids);
        Map<String, String> nomiComuni = catalogo.nomiComuni(letta.elementi().stream()
                .map(AccountAmministrativo::comuneCodice).filter(Objects::nonNull).collect(Collectors.toSet()));
        List<AccountJson> elementi = letta.elementi().stream().map(account -> AccountJson.da(account,
                nomiComuni.getOrDefault(account.comuneCodice(), account.comuneCodice()),
                altriComuni.getOrDefault(account.id(), List.of()), omonimi.contains(account.id()))).toList();
        return new PaginaAccountJson(elementi, letta.pagina(), letta.dimensione(), letta.totale(),
                elenco.contaPerStato(attore));
    }

    /**
     * Pagina dell'elenco Account.
     *
     * @param elementi account della pagina, prima le OPT e poi gli operatori, ciascun gruppo per nome
     * @param pagina numero della pagina, da zero
     * @param dimensione numero massimo di account per pagina
     * @param totale account che rispettano la ricerca
     * @param perStato account di OPT e operatori per stato, senza filtri, zero compreso
     */
    record PaginaAccountJson(List<AccountJson> elementi, int pagina, int dimensione, long totale,
            Map<StatoUtenza, Long> perStato) {}

    /**
     * Account come lo mostra la scheda Account del Banco.
     *
     * @param id identificativo dell'account
     * @param nome denominazione dell'OPT o nome e cognome dell'operatore
     * @param email email di accesso
     * @param riferimento codice struttura per un'OPT, tipologia per un operatore
     * @param comune nome del comune della sede o del territorio, {@code null} se non indicato
     * @param comuneCodice codice del comune nel catalogo, {@code null} se non indicato
     * @param ruolo {@code OPT} o {@code OPERATORE}
     * @param stato stato dell'account
     * @param referente nome e cognome del referente dell'OPT, {@code null} se non indicato
     * @param referenteTelefono telefono del referente, {@code null} se non indicato
     * @param conservatoFino per un account revocato, primo istante in cui i dati sono scaduti
     * @param profiloConservato per un account revocato, {@code true} se riattivato ritrova il profilo
     * @param creatoIl istante della creazione, {@code null} se non registrato
     * @param creatoDa nome dell'account del Banco che lo ha creato, {@code null} se non registrato
     * @param invitoInviatoIl istante dell'ultimo link di attivazione non ancora usato
     * @param invitoScadenza scadenza di quel link
     * @param altriComuni comuni in cui un operatore lavora oltre a quello scelto dal Banco, in ordine alfabetico
     * @param omonimo {@code true} se un altro account dello stesso ruolo ha lo stesso nome, in qualsiasi pagina
     */
    record AccountJson(UUID id, String nome, String email, String riferimento, String comune, String comuneCodice,
            String ruolo,
            String stato, String referente, String referenteTelefono, Instant conservatoFino,
            Boolean profiloConservato, Instant creatoIl, String creatoDa, Instant invitoInviatoIl,
            Instant invitoScadenza, List<String> altriComuni, boolean omonimo) {

        static AccountJson da(AccountAmministrativo account, String comune, List<String> altriComuni,
                boolean omonimo) {
            var referente = account.referente();
            var revoca = account.revoca();
            var creazione = account.creazione();
            var invito = account.invito();
            return new AccountJson(account.id(), account.nomeVisualizzato(), account.email(), account.riferimento(),
                    comune, account.comuneCodice(), account.ruolo().name(), account.stato().name(),
                    referente == null ? null : referente.nomeCompleto(),
                    referente == null ? null : referente.telefono(),
                    revoca == null ? null : revoca.conservatoFinoAl(),
                    revoca == null ? null : revoca.profiloConservato(),
                    creazione == null ? null : creazione.il(), creazione == null ? null : creazione.autore(),
                    invito == null ? null : invito.inviatoIl(), invito == null ? null : invito.scadenza(),
                    altriComuni, omonimo);
        }
    }
}
