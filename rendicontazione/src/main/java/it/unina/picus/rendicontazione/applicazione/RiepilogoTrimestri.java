package it.unina.picus.rendicontazione.applicazione;

import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.rendicontazione.applicazione.RiepilogoTrimestre.Avanzamento;
import it.unina.picus.rendicontazione.dominio.ArchivioSchede;
import it.unina.picus.rendicontazione.dominio.Compilatori;
import it.unina.picus.rendicontazione.dominio.Compilatori.Nominativo;
import it.unina.picus.rendicontazione.dominio.Completezza;
import it.unina.picus.rendicontazione.dominio.CompletezzeTrimestri;
import it.unina.picus.rendicontazione.dominio.RegoleAccessoMonitoraggio;
import it.unina.picus.rendicontazione.dominio.SchedaInElenco;
import it.unina.picus.rendicontazione.dominio.TipoScheda;
import it.unina.picus.rendicontazione.dominio.Trimestre;
import it.unina.picus.rendicontazione.comune.Pagina;
import it.unina.picus.rendicontazione.comune.Paginazione;
import it.unina.picus.rendicontazione.comune.RicercaTestuale;
import it.unina.picus.rendicontazione.comune.IdentitaAutenticata;

/**
 * Quadro di un trimestre per il Banco: totali, schede ricevute e attese, chi ha inviato e chi no. Sono attesi gli
 * account attivi e quelli, ora revocati, che hanno inviato la scheda del trimestre. Gli account vengono dalla replica
 * dei compilatori, aggiornata dagli eventi di Utenze.
 *
 * <p>Ricevute, attese e stato delle schede degli operatori vengono insieme dall'ultima verifica di completezza
 * confermata da Utenze. Finché il trimestre non ne ha una (mai verificato, come al primo avvio, o in attesa dopo un
 * invio o un evento) il quadro è provvisorio: numeri dalla replica e verifica {@code IN_ATTESA}.</p>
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
    private final Compilatori compilatori;
    private final CompletezzeTrimestri completezze;
    private final CalendarioMonitoraggio calendario;

    RiepilogoTrimestri(ArchivioSchede archivio, Compilatori compilatori, CompletezzeTrimestri completezze,
            CalendarioMonitoraggio calendario) {
        this.archivio = archivio;
        this.compilatori = compilatori;
        this.completezze = completezze;
        this.calendario = calendario;
    }

    /**
     * @param attore identità verificata del Banco
     * @param trimestre trimestre da riepilogare
     * @return totali e avanzamento del trimestre; per gli operatori i numeri dell'ultima verifica confermata o, se
     *         manca, quelli provvisori della replica
     * @throws SecurityException se l'attore non è il Banco
     * @throws it.unina.picus.rendicontazione.dominio.DatiSchedaNonValidiException se il trimestre non è concluso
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
        Optional<Completezza> confermata = completezze.di(trimestre).filter(Completezza::confermata);
        confermata.ifPresent(completezza -> avanzamento.put(TipoScheda.OPERATORE,
                new Avanzamento(completezza.ricevuti(), completezza.attesi())));
        return new RiepilogoTrimestre(trimestre, archivio.totali(trimestre), avanzamento, confermata.isEmpty());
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
     * @throws it.unina.picus.rendicontazione.dominio.DatiSchedaNonValidiException se il trimestre non è concluso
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
        Map<UUID, Nominativo> nominativi = compilatori.nominativi(attesi);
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
        return new HashSet<>(compilatori.attivi(tipo));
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
