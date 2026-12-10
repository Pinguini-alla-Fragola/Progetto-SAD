package it.unina.picus.registro.web;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import it.unina.picus.registro.interno.dominio.EsitoOperazione;
import it.unina.picus.registro.interno.dominio.FiltroRegistro;
import it.unina.picus.shared.operazioni.GruppoOperazioni;
import it.unina.picus.shared.OraDiRoma;
import it.unina.picus.shared.ParametriElenco;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Legge i criteri del registro dai parametri della richiesta. Il periodo è fatto di giorni interi di Roma, primo e
 * ultimo compresi. Operazione e gruppo valgono insieme: un'operazione di un altro gruppo non trova nulla.
 */
final class CriteriRegistro {

    /** Valore del filtro sull'esito che raccoglie tutte le operazioni non riuscite. */
    static final String NON_RIUSCITE = "NON_RIUSCITE";

    private static final Map<String, Set<EsitoOperazione>> ESITI = esiti();
    private static final Map<String, RuoloUtente> RUOLI = perNome(RuoloUtente.values(), Enum::name);
    private static final Map<String, GruppoOperazioni> GRUPPI = perNome(GruppoOperazioni.values(), Enum::name);

    private CriteriRegistro() {
    }

    /**
     * Criteri del registro; i parametri non ammessi restano in {@code parametri} fino alla verifica.
     *
     * @param parametri raccolta dei parametri non ammessi
     * @param percorsi operazioni dichiarate
     * @param richiesta valori ricevuti
     * @return criteri letti
     */
    static FiltroRegistro leggi(ParametriElenco parametri, PercorsiTracciati percorsi, Richiesta richiesta) {
        LocalDate dal = parametri.data("dal", richiesta.dal());
        LocalDate al = parametri.data("al", richiesta.al());
        if (dal != null && al != null && al.isBefore(dal)) {
            parametri.segnala("al", "La data finale precede quella iniziale");
        }
        GruppoOperazioni gruppo = parametri.scelta("gruppo", richiesta.gruppo(), GRUPPI);
        String operazione = parametri.scelta("operazione", richiesta.operazione(),
                perNome(percorsi.codici().toArray(String[]::new), Function.identity()));
        Set<EsitoOperazione> esiti = parametri.scelta("esito", richiesta.esito(), ESITI);
        RuoloUtente ruolo = parametri.scelta("ruolo", richiesta.ruolo(), RUOLI);
        UUID account = parametri.identificativo("account", richiesta.account());
        return new FiltroRegistro(inizio(dal), inizio(al == null ? null : al.plusDays(1)),
                operazioni(percorsi, gruppo, operazione), esiti, ruolo, account);
    }

    private static Instant inizio(LocalDate giorno) {
        return giorno == null ? null : giorno.atStartOfDay(OraDiRoma.FUSO).toInstant();
    }

    private static Set<String> operazioni(PercorsiTracciati percorsi, GruppoOperazioni gruppo, String operazione) {
        if (gruppo == null) {
            return operazione == null ? null : Set.of(operazione);
        }
        Set<String> delGruppo = percorsi.codici(gruppo);
        if (operazione == null) {
            return delGruppo;
        }
        return delGruppo.contains(operazione) ? Set.of(operazione) : Set.of();
    }

    private static Map<String, Set<EsitoOperazione>> esiti() {
        Map<String, Set<EsitoOperazione>> esiti = Arrays.stream(EsitoOperazione.values())
                .collect(Collectors.toMap(esito -> esito.name().toLowerCase(Locale.ROOT), EnumSet::of));
        esiti.put(NON_RIUSCITE.toLowerCase(Locale.ROOT), EnumSet.complementOf(EnumSet.of(EsitoOperazione.RIUSCITA)));
        return Map.copyOf(esiti);
    }

    private static <T> Map<String, T> perNome(T[] valori, Function<T, String> nome) {
        return Arrays.stream(valori)
                .collect(Collectors.toUnmodifiableMap(valore -> nome.apply(valore).toLowerCase(Locale.ROOT),
                        Function.identity()));
    }

    /**
     * Parametri della consultazione come arrivano dalla pagina web; ognuno è facoltativo.
     *
     * @param dal primo giorno compreso, {@code 2026-03-14}
     * @param al ultimo giorno compreso
     * @param gruppo codice del gruppo di operazioni
     * @param operazione codice dell'operazione
     * @param esito codice dell'esito, oppure {@value #NON_RIUSCITE}
     * @param ruolo ruolo dell'account
     * @param account identificativo dell'account
     */
    record Richiesta(String dal, String al, String gruppo, String operazione, String esito, String ruolo,
            String account) {
    }
}
