package it.unina.picus.rendicontazione.utenze;

import java.util.List;
import java.util.UUID;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

/**
 * API interne di Utenze in PICUS ({@code /interno/**}), chiamate con il token di servizio. Le risposte sono le
 * fotografie descritte nel contratto: nessun dato oltre quelli che il servizio usa.
 */
@HttpExchange("/interno")
public interface ClientUtenze {

    /**
     * @param operatoreId account dell'operatore
     * @return nome, cognome e codice fiscale registrati dal Banco
     * @throws org.springframework.web.client.HttpClientErrorException.NotFound se l'account non è un operatore
     */
    @GetExchange("/operatori/{operatoreId}/anagrafica")
    AnagraficaJson anagrafica(@PathVariable UUID operatoreId);

    /**
     * @param ruolo {@code OPERATORE} oppure {@code OPT}
     * @return gli account attivi del ruolo adesso
     */
    @GetExchange("/compilatori/attivi")
    AttiviJson attivi(@RequestParam String ruolo);

    /**
     * @param pagina numero della pagina, da zero
     * @param dimensione account per pagina
     * @param sequenza sequenza della fotografia letta con la prima pagina; {@code null} per la prima
     * @return una pagina della fotografia di tutti gli account OPT e OPERATORE, in qualsiasi stato
     */
    @GetExchange("/compilatori")
    PaginaCompilatoriJson compilatori(@RequestParam int pagina, @RequestParam int dimensione,
            @RequestParam(required = false) Long sequenza);

    /**
     * Anagrafica di un operatore.
     *
     * @param nome nome
     * @param cognome cognome
     * @param codiceFiscale codice fiscale; {@code null} se il Banco non l'ha registrato
     */
    record AnagraficaJson(String nome, String cognome, String codiceFiscale) {}

    /**
     * Account attivi di un ruolo.
     *
     * @param ruolo ruolo letto
     * @param ids account attivi
     * @param sequenza ultima sequenza degli eventi di Utenze al momento della lettura
     */
    record AttiviJson(String ruolo, List<UUID> ids, long sequenza) {}

    /**
     * Pagina della fotografia dei compilatori.
     *
     * @param sequenza sequenza degli eventi a cui risale la fotografia, uguale in tutte le pagine
     * @param pagina numero della pagina
     * @param totalePagine pagine della fotografia
     * @param compilatori account della pagina
     */
    record PaginaCompilatoriJson(long sequenza, int pagina, int totalePagine, List<CompilatoreJson> compilatori) {}

    /**
     * Account OPT od OPERATORE come lo descrive l'evento {@code AccountAggiornato}.
     *
     * @param accountId account
     * @param ruolo {@code OPT} oppure {@code OPERATORE}
     * @param stato stato dell'account
     * @param nome nome visualizzato
     * @param riferimento codice struttura per una OPT, tipologia per un operatore; {@code null} se manca
     * @param sequenza sequenza dell'ultimo evento dell'account
     */
    record CompilatoreJson(UUID accountId, String ruolo, String stato, String nome, String riferimento,
            long sequenza) {}
}
