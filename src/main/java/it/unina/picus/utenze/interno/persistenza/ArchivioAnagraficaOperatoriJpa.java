package it.unina.picus.utenze.interno.persistenza;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import it.unina.picus.utenze.interno.applicazione.ArchivioAnagraficaOperatori;
import it.unina.picus.utenze.interno.dominio.NomeOperatore;
import it.unina.picus.utenze.interno.persistenza.OperatoreMisuraRepository.MisuraOperatore;
import it.unina.picus.utenze.interno.persistenza.ProfiloOperatoreRepository.RigaAnagrafica;

/**
 * Anagrafica degli operatori su PostgreSQL: tabelle {@code utenze_profili_operatore}, {@code utenze_account} e
 * {@code utenze_operatori_misure}. L'intero elenco costa due query, qualunque sia il numero di operatori.
 */
@Repository
@Transactional(readOnly = true)
class ArchivioAnagraficaOperatoriJpa implements ArchivioAnagraficaOperatori {

    private static final Comparator<AnagraficaOperatore> PER_COGNOME = Comparator
            .comparing((AnagraficaOperatore a) -> a.cognome().toLowerCase(Locale.ITALIAN))
            .thenComparing(a -> a.nome().toLowerCase(Locale.ITALIAN))
            .thenComparing(AnagraficaOperatore::codiceFiscale, Comparator.nullsLast(Comparator.naturalOrder()));

    private final ProfiloOperatoreRepository profili;
    private final OperatoreMisuraRepository misure;

    ArchivioAnagraficaOperatoriJpa(ProfiloOperatoreRepository profili, OperatoreMisuraRepository misure) {
        this.profili = profili;
        this.misure = misure;
    }

    @Override
    public List<AnagraficaOperatore> esportabili() {
        Map<UUID, Set<Long>> perOperatore = perOperatore(misure.diOperatoriEsportabili());
        return profili.anagraficheEsportabili().stream()
                .map(riga -> anagrafica(riga, perOperatore.getOrDefault(riga.accountId(), Set.of())))
                .sorted(PER_COGNOME)
                .toList();
    }

    @Override
    public Optional<AnagraficaOperatore> perCodiceFiscale(String codiceFiscale) {
        return profili.anagraficaPerCodiceFiscale(codiceFiscale).map(this::conMisure);
    }

    @Override
    public Optional<AnagraficaOperatore> perEmail(String email) {
        return profili.anagraficaPerEmail(email).map(this::conMisure);
    }

    private AnagraficaOperatore conMisure(RigaAnagrafica riga) {
        return anagrafica(riga, perOperatore(misure.diOperatore(riga.accountId())).getOrDefault(riga.accountId(),
                Set.of()));
    }

    private static Map<UUID, Set<Long>> perOperatore(List<MisuraOperatore> righe) {
        return righe.stream().collect(Collectors.groupingBy(MisuraOperatore::accountId,
                Collectors.mapping(MisuraOperatore::misuraId, Collectors.toUnmodifiableSet())));
    }

    /** Gli operatori creati prima dei campi separati hanno solo il nome dell'account, diviso al primo spazio. */
    private static AnagraficaOperatore anagrafica(RigaAnagrafica riga, Set<Long> misure) {
        var nome = riga.nome() == null ? NomeOperatore.dividi(riga.nomeAccount())
                : new NomeOperatore(riga.nome(), riga.cognome());
        return new AnagraficaOperatore(nome.nome(), nome.cognome(), riga.codiceFiscale(), riga.email(),
                riga.telefono(), riga.tipologia(), riga.comuneCodice(), misure, riga.centroPicus(),
                riga.stato() == StatoUtenza.REVOCATO);
    }
}
