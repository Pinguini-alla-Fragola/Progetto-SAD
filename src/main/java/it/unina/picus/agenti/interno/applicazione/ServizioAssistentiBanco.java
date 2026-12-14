package it.unina.picus.agenti.interno.applicazione;

import java.time.Clock;
import java.text.Normalizer;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.agenti.interno.dominio.Collegamento;
import it.unina.picus.agenti.interno.dominio.DominioAmmesso;
import it.unina.picus.agenti.interno.dominio.ImpostazioneConferma;
import it.unina.picus.agenti.interno.dominio.ImpostazioneRuolo;
import it.unina.picus.agenti.interno.dominio.TentativoCollegamento;
import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.NomiAccountApi;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Quello che il Banco vede degli assistenti di tutti gli account: il riepilogo della scheda «Assistenti AI» delle
 * impostazioni, con quanti assistenti sono collegati per ruolo e per assistente, e l'elenco dei collegamenti nella scheda
 * Logs, da cui può scollegarne uno di qualsiasi account. Il nome degli account arriva dal modulo Utenze.
 */
@Service
public class ServizioAssistentiBanco {

    private static final Logger LOG = LoggerFactory.getLogger(ServizioAssistentiBanco.class);
    private static final String ACCOUNT_SCONOSCIUTO = "Account non trovato";

    private final ServizioImpostazioniAssistenti impostazioni;
    private final ServizioCollegamenti collegamenti;
    private final ArchivioAssistenti archivio;
    private final NomiAccountApi nomi;
    private final Clock clock;

    ServizioAssistentiBanco(ServizioImpostazioniAssistenti impostazioni, ServizioCollegamenti collegamenti,
            ArchivioAssistenti archivio, NomiAccountApi nomi, Clock clock) {
        this.impostazioni = impostazioni;
        this.collegamenti = collegamenti;
        this.archivio = archivio;
        this.nomi = nomi;
        this.clock = clock;
    }

    /**
     * Riepilogo della scheda «Assistenti AI» delle impostazioni del Banco.
     *
     * @param attore identità verificata del Banco
     * @return ruoli, assistenti ammessi e tentativi con i conteggi dei collegati, e dove si confermano le azioni
     */
    @Transactional(readOnly = true)
    public Riepilogo riepilogo(IdentitaAutenticata attore) {
        verificaBanco(attore);
        List<Collegamento> attivi = archivio.collegamentiAttivi(clock.instant());
        Map<RuoloUtente, Long> perRuolo = perRuolo(attivi);
        Map<String, Long> perAssistente = perAssistente(attivi);
        List<RuoloConCollegati> ruoli = impostazioni.ruoli(attore).stream()
                .map(ruolo -> new RuoloConCollegati(ruolo, perRuolo.getOrDefault(ruolo.ruolo(), 0L))).toList();
        List<AmmessoConCollegati> ammessi = impostazioni.domini(attore).stream()
                .map(dominio -> new AmmessoConCollegati(dominio, perAssistente.getOrDefault(dominio.host(), 0L)))
                .toList();
        List<TentativoCollegamento> tentativi = impostazioni.tentativi(attore);
        Map<UUID, String> nomiAccount = nomi.nomiVisualizzati(tentativi.stream()
                .map(TentativoCollegamento::accountId).collect(Collectors.toSet()));
        List<TentativoConAccount> conAccount = tentativi.stream().map(tentativo -> new TentativoConAccount(tentativo,
                nomiAccount.getOrDefault(tentativo.accountId(), ACCOUNT_SCONOSCIUTO))).toList();
        return new Riepilogo(ruoli, ammessi, conAccount, impostazioni.conferma(attore));
    }

    /**
     * Assistenti collegati di tutti gli account, dal collegamento più recente.
     *
     * @param attore identità verificata del Banco
     * @param filtro ruolo, assistente e testo cercato nel nome dell'account; campi {@code null} per non filtrare
     * @return collegamenti filtrati e conteggi su tutti i collegamenti attivi
     */
    @Transactional(readOnly = true)
    public Collegati collegati(IdentitaAutenticata attore, FiltroCollegati filtro) {
        verificaBanco(attore);
        List<Collegamento> attivi = archivio.collegamentiAttivi(clock.instant());
        Map<UUID, String> nomiAccount = nomi.nomiVisualizzati(attivi.stream().map(Collegamento::accountId)
                .collect(Collectors.toCollection(HashSet::new)));
        Map<String, DominioAmmesso> ammessi = impostazioni.domini(attore).stream()
                .collect(Collectors.toMap(DominioAmmesso::host, Function.identity()));
        String cercato = filtro.testo() == null || filtro.testo().isBlank() ? null : semplice(filtro.testo());
        List<CollegatoConAccount> trovati = attivi.stream()
                .filter(c -> filtro.ruolo() == null || c.ruolo() == filtro.ruolo())
                .filter(c -> filtro.assistente() == null || filtro.assistente().equals(c.clientHost()))
                .map(c -> new CollegatoConAccount(c, nomiAccount.getOrDefault(c.accountId(), ACCOUNT_SCONOSCIUTO),
                        nomeAssistente(c, ammessi)))
                .filter(c -> cercato == null || semplice(c.account()).contains(cercato))
                .toList();
        return new Collegati(trovati, perRuolo(attivi), perAssistente(attivi));
    }

    /**
     * Scollega un assistente di qualsiasi account: il suo token di rinnovo e quelli di accesso già emessi non valgono
     * più. La persona può ricollegarlo, se ruolo e assistente restano ammessi.
     *
     * @param attore identità verificata del Banco
     * @param id collegamento da chiudere
     * @throws NoSuchElementException se il collegamento non esiste o è già chiuso
     */
    @Transactional
    public void scollega(IdentitaAutenticata attore, String id) {
        verificaBanco(attore);
        Collegamento collegamento = archivio.collegamento(id).filter(c -> c.attivoIl(clock.instant()))
                .orElseThrow(NoSuchElementException::new);
        collegamenti.revoca(collegamento.id(), "scollegato dal Banco");
        LOG.info("Assistente {} dell'account {} scollegato dal Banco con l'account {}", collegamento.id(),
                collegamento.accountId(), attore.accountId());
    }

    private static Map<RuoloUtente, Long> perRuolo(List<Collegamento> attivi) {
        Map<RuoloUtente, Long> conteggi = new EnumMap<>(RuoloUtente.class);
        for (RuoloUtente ruolo : RuoloUtente.values()) {
            conteggi.put(ruolo, 0L);
        }
        attivi.forEach(c -> conteggi.merge(c.ruolo(), 1L, Long::sum));
        return conteggi;
    }

    private static Map<String, Long> perAssistente(List<Collegamento> attivi) {
        return attivi.stream().collect(Collectors.groupingBy(Collegamento::clientHost, TreeMap::new,
                Collectors.counting()));
    }

    /** Il nome dato dal Banco all'assistente ammesso, altrimenti quello dichiarato dal client al collegamento. */
    private static String nomeAssistente(Collegamento collegamento, Map<String, DominioAmmesso> ammessi) {
        DominioAmmesso ammesso = ammessi.get(collegamento.clientHost());
        return ammesso != null && ammesso.nome() != null && !ammesso.nome().isBlank() ? ammesso.nome()
                : collegamento.clientNome();
    }

    /** Minuscole e senza accenti, per cercare come la rubrica. */
    private static String semplice(String testo) {
        return Normalizer.normalize(testo.strip(), Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT);
    }

    private static void verificaBanco(IdentitaAutenticata attore) {
        ControlloAccesso.richiedi(attore != null && attore.ruolo() == RuoloUtente.BANCO,
                "Assistenti degli account riservati al Banco");
    }

    /**
     * Filtri dell'elenco dei collegamenti.
     *
     * @param ruolo ruolo dell'account; {@code null} per tutti
     * @param assistente dominio dell'assistente; {@code null} per tutti
     * @param testo parte del nome dell'account; {@code null} per tutti
     */
    public record FiltroCollegati(RuoloUtente ruolo, String assistente, String testo) {}

    /**
     * Riepilogo per le impostazioni.
     *
     * @param ruoli interruttori dei tre ruoli con i collegati
     * @param ammessi assistenti ammessi con i collegati
     * @param tentativi tentativi in sospeso con il nome dell'account
     * @param conferma dove si confermano le azioni
     */
    public record Riepilogo(List<RuoloConCollegati> ruoli, List<AmmessoConCollegati> ammessi,
            List<TentativoConAccount> tentativi, ImpostazioneConferma conferma) {}

    /**
     * @param impostazione interruttore del ruolo
     * @param collegati assistenti collegati dagli account del ruolo
     */
    public record RuoloConCollegati(ImpostazioneRuolo impostazione, long collegati) {}

    /**
     * @param ammesso assistente ammesso
     * @param collegati collegamenti attivi dal suo dominio
     */
    public record AmmessoConCollegati(DominioAmmesso ammesso, long collegati) {}

    /**
     * @param tentativo tentativo in sospeso
     * @param account nome visualizzato dell'account che ha provato
     */
    public record TentativoConAccount(TentativoCollegamento tentativo, String account) {}

    /**
     * Collegamenti per la scheda Logs.
     *
     * @param collegamenti collegamenti che rispettano il filtro
     * @param perRuolo collegamenti attivi per ruolo, senza filtro
     * @param perAssistente collegamenti attivi per dominio dell'assistente, senza filtro
     */
    public record Collegati(List<CollegatoConAccount> collegamenti, Map<RuoloUtente, Long> perRuolo,
            Map<String, Long> perAssistente) {}

    /**
     * @param collegamento collegamento attivo
     * @param account nome visualizzato dell'account
     * @param assistente nome dell'assistente
     */
    public record CollegatoConAccount(Collegamento collegamento, String account, String assistente) {}
}
