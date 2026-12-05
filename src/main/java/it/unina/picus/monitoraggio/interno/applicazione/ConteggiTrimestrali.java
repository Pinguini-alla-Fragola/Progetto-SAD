package it.unina.picus.monitoraggio.interno.applicazione;

import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import it.unina.picus.monitoraggio.api.MonitoraggioApi.ConteggioOpt;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.VoceMisura;
import it.unina.picus.monitoraggio.interno.applicazione.ConsultazioneConteggiOpt.ConteggioEsatto;
import it.unina.picus.monitoraggio.interno.applicazione.ConsultazioneConteggiOpt.TotaleEsatto;
import it.unina.picus.monitoraggio.interno.dominio.RisorsaMonitoraggioNonTrovataException;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi;

final class ConteggiTrimestrali {

    private static final BigInteger MASSIMO_CONTEGGIO_LONG = BigInteger.valueOf(Long.MAX_VALUE);

    private ConteggiTrimestrali() {}

    static void verificaOpt(UtenzeApi utenze, UUID optId) {
        if (optId != null) {
            var account = utenze.cercaAccount(optId)
                    .orElseThrow(() -> new RisorsaMonitoraggioNonTrovataException("Organizzazione partner non trovata."));
            if (account.ruolo() != RuoloUtente.OPT) {
                throw new RisorsaMonitoraggioNonTrovataException("L'account indicato non è una OPT.");
            }
        }
    }

    /**
     * Somma le dichiarazioni correnti per OPT, misura e voce. Una chiave nasce solo da una
     * dichiarazione effettiva, perciò uno zero dichiarato compare e una voce mancante resta assente.
     *
     * @param righe valori correnti dei trimestri selezionati
     * @return totali esatti nell'ordine in cui le chiavi compaiono nelle righe
     */
    static List<ConteggioEsatto> cumula(Iterable<ConteggioOpt> righe) {
        record Chiave(UUID optId, long misuraId, String voce) {}
        Map<Chiave, BigInteger> cumulativi = new LinkedHashMap<>();

        for (ConteggioOpt riga : righe) {
            VoceMisura voce = riga.conteggio();
            var chiave = new Chiave(riga.optId(), voce.misuraId(), voce.voce());
            cumulativi.merge(chiave, BigInteger.valueOf(voce.valore()), BigInteger::add);
        }

        return cumulativi.entrySet().stream()
                .map(entry -> {
                    var chiave = entry.getKey();
                    return new ConteggioEsatto(chiave.optId(), chiave.misuraId(), chiave.voce(), entry.getValue());
                })
                .toList();
    }

    /**
     * Somma i conteggi di tutte le OPT per misura e voce. Una chiave nasce solo da una dichiarazione effettiva.
     *
     * @param conteggi conteggi esatti per OPT, misura e voce
     * @return totali nell'ordine in cui misura e voce compaiono nei conteggi
     */
    static List<TotaleEsatto> totaliTraLeOpt(List<ConteggioEsatto> conteggi) {
        record Chiave(long misuraId, String voce) {}
        Map<Chiave, BigInteger> totali = new LinkedHashMap<>();
        for (ConteggioEsatto conteggio : conteggi) {
            totali.merge(new Chiave(conteggio.misuraId(), conteggio.voce()), conteggio.valore(), BigInteger::add);
        }
        return totali.entrySet().stream()
                .map(entry -> new TotaleEsatto(entry.getKey().misuraId(), entry.getKey().voce(), entry.getValue()))
                .toList();
    }

    /**
     * Converte i totali nel tipo con valore {@code long} del contratto applicativo esistente.
     *
     * @param totali conteggi esatti del periodo
     * @return conteggi rappresentabili nel contratto applicativo
     * @throws IllegalStateException se un totale supera il limite del tipo restituito
     */
    static List<ConteggioOpt> convertiInConteggi(List<ConteggioEsatto> totali) {
        return totali.stream().map(totale -> {
            if (totale.valore().compareTo(MASSIMO_CONTEGGIO_LONG) > 0) {
                throw new IllegalStateException(
                        "Il totale cumulativo per la voce " + totale.voce() + " supera il limite massimo rappresentabile.");
            }
            return new ConteggioOpt(totale.optId(),
                    new VoceMisura(totale.misuraId(), totale.voce(), totale.valore().longValueExact()));
        }).toList();
    }
}
