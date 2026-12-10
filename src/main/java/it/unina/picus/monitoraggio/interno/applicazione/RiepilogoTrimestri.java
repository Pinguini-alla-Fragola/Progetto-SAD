package it.unina.picus.monitoraggio.interno.applicazione;

import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.monitoraggio.interno.applicazione.RiepilogoTrimestre.Avanzamento;
import it.unina.picus.monitoraggio.interno.dominio.ArchivioSchede;
import it.unina.picus.monitoraggio.interno.dominio.RegoleAccessoMonitoraggio;
import it.unina.picus.monitoraggio.interno.dominio.SchedaInElenco;
import it.unina.picus.monitoraggio.interno.dominio.TipoScheda;
import it.unina.picus.monitoraggio.interno.dominio.Trimestre;
import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.shared.RicercaTestuale;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.NomiAccountApi;
import it.unina.picus.utenze.api.NomiAccountApi.Nominativo;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.utenze.api.UtenzeApi.AccountSintetico;

/**
 * Quadro di un trimestre per il Banco: totali, schede ricevute e attese, chi ha inviato e chi no. Sono attesi gli
 * account attivi e quelli, ora revocati, che hanno inviato la scheda del trimestre.
 */
@Service
public class RiepilogoTrimestri {

    private static final String SENZA_NOME = "Account non disponibile";

    /** Prima chi manca, in ordine di nome; poi chi ha inviato, dalla scheda cambiata più di recente. */
    private static final Comparator<Invio> ORDINE = Comparator
            .comparing((Invio invio) -> invio.scheda() != null)
            .thenComparing(Invio::ultimaModifica, Comparator.nullsFirst(Comparator.reverseOrder()))
            .thenComparing(Invio::nome, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(Invio::accountId);

    private final ArchivioSchede archivio;
    private final UtenzeApi utenze;
    private final NomiAccountApi nomi;
    private final CalendarioMonitoraggio calendario;

    RiepilogoTrimestri(ArchivioSchede archivio, UtenzeApi utenze, NomiAccountApi nomi,
            CalendarioMonitoraggio calendario) {
        this.archivio = archivio;
        this.utenze = utenze;
        this.nomi = nomi;
        this.calendario = calendario;
    }

    /**
     * @param attore identità verificata del Banco
     * @param trimestre trimestre da riepilogare
     * @return totali e avanzamento del trimestre
     * @throws SecurityException se l'attore non è il Banco
     * @throws it.unina.picus.monitoraggio.interno.dominio.DatiSchedaNonValidiException se il trimestre non è concluso
     */
    @Transactional(readOnly = true)
    public RiepilogoTrimestre riepilogo(IdentitaAutenticata attore, Trimestre trimestre) {
        RegoleAccessoMonitoraggio.verificaBanco(attore);
        calendario.concluso(trimestre);
        Map<TipoScheda, Avanzamento> avanzamento = new EnumMap<>(TipoScheda.class);
        for (TipoScheda tipo : TipoScheda.values()) {
            Set<UUID> autori = archivio.autoriDelTrimestre(trimestre, tipo);
            Set<UUID> attesi = attivi(tipo);
            attesi.addAll(autori);
            avanzamento.put(tipo, new Avanzamento(autori.size(), attesi.size()));
        }
        return new RiepilogoTrimestre(trimestre, archivio.totali(trimestre), avanzamento);
    }

    /**
     * @param attore identità verificata del Banco
     * @param trimestre trimestre degli invii
     * @param tipo schede degli operatori o delle OPT
     * @param filtro righe da mostrare
     * @param testo parole da cercare nel nome o nel riferimento; vuoto per non filtrare
     * @param pagina pagina richiesta
     * @return una pagina degli account attesi, prima chi manca
     * @throws SecurityException se l'attore non è il Banco
     * @throws it.unina.picus.monitoraggio.interno.dominio.DatiSchedaNonValidiException se il trimestre non è concluso
     */
    @Transactional(readOnly = true)
    public Pagina<Invio> invii(IdentitaAutenticata attore, Trimestre trimestre, TipoScheda tipo, FiltroInvii filtro,
            String testo, Paginazione pagina) {
        RegoleAccessoMonitoraggio.verificaBanco(attore);
        calendario.concluso(trimestre);
        Map<UUID, SchedaInElenco> schede = archivio.inElencoDelTrimestre(trimestre, tipo).stream()
                .collect(Collectors.toMap(scheda -> scheda.sintesi().autoreId(), Function.identity()));
        Set<UUID> attesi = attivi(tipo);
        attesi.addAll(schede.keySet());
        Map<UUID, Nominativo> nominativi = nomi.nominativi(attesi);
        List<String> termini = RicercaTestuale.termini(testo);
        List<Invio> righe = attesi.stream()
                .map(id -> invio(id, nominativi.get(id), schede.get(id)))
                .filter(filtro::ammette)
                .filter(invio -> termini.stream().allMatch(termine -> trovato(invio, termine)))
                .sorted(ORDINE)
                .toList();
        int primo = Math.min(pagina.primo(), righe.size());
        return Pagina.di(righe.subList(primo, Math.min(primo + pagina.dimensione(), righe.size())), pagina,
                righe.size());
    }

    /**
     * @param attore identità verificata del Banco
     * @return gli anni con almeno una scheda, dal più recente, e i trimestri che si possono scegliere
     * @throws SecurityException se l'attore non è il Banco
     */
    @Transactional(readOnly = true)
    public PeriodiMonitoraggio periodi(IdentitaAutenticata attore) {
        RegoleAccessoMonitoraggio.verificaBanco(attore);
        return new PeriodiMonitoraggio(archivio.anni(), Trimestre.primo(), calendario.ultimoConcluso());
    }

    private Set<UUID> attivi(TipoScheda tipo) {
        return utenze.elencoAccountAttivi(tipo.ruolo()).stream()
                .map(AccountSintetico::id)
                .collect(Collectors.toCollection(HashSet::new));
    }

    private static Invio invio(UUID accountId, Nominativo nominativo, SchedaInElenco scheda) {
        return nominativo == null ? Invio.di(accountId, SENZA_NOME, null, false, scheda)
                : Invio.di(accountId, nominativo.nome(), nominativo.riferimento(), nominativo.omonimo(), scheda);
    }

    private static boolean trovato(Invio invio, String termine) {
        return RicercaTestuale.contieneParola(invio.nome(), termine)
                || (invio.riferimento() != null && RicercaTestuale.contieneParola(invio.riferimento(), termine));
    }
}
