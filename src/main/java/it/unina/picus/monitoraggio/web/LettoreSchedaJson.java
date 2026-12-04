package it.unina.picus.monitoraggio.web;

import it.unina.picus.monitoraggio.api.MonitoraggioApi.DatiSchedaOperatore;
import it.unina.picus.monitoraggio.interno.dominio.DatiSchedaNonValidiException;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.shared.LettoreJsonRigoroso;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;

/**
 * Lettura della scheda con il lettore JSON condiviso. Qui restano solo il limite di dimensione del corpo e il
 * controllo dei conteggi, che la scheda segnala come campo da compilare.
 */
@Component
class LettoreSchedaJson {

    private static final int MASSIMO_BYTE = 65_536;
    private final LettoreJsonRigoroso lettore;

    /** Usa il lettore JSON rigoroso dell'applicazione. */
    LettoreSchedaJson(LettoreJsonRigoroso lettore) {
        this.lettore = lettore;
    }

    /** Legge un oggetto JSON di dimensione limitata e restituisce i soli dati dichiarabili. */
    DatiSchedaOperatore leggi(InputStream corpo) throws IOException {
        byte[] contenuto = corpo.readNBytes(MASSIMO_BYTE + 1);
        if (contenuto.length > MASSIMO_BYTE) {
            throw errore("dati", "La scheda supera la dimensione consentita");
        }
        return lettore.leggi(new ByteArrayInputStream(contenuto), Invio.class).aDati();
    }

    private static DatiSchedaNonValidiException errore(String campo, String messaggio) {
        return new DatiSchedaNonValidiException(Map.of(campo, messaggio));
    }

    /**
     * Dati ricevuti via HTTP, prima della copia immutabile dei conteggi nel contratto Java. Un conteggio
     * {@code null} arriva fin qui e si segnala come gli altri conteggi mancanti.
     */
    @JsonRigoroso(campo = "dati", messaggio = "Formato non valido")
    private record Invio(String nome, String cognome, String luogoNascita, LocalDate dataNascita,
                         String codiceFiscale, String qualifica, String tipologiaContratto, String areaLivello,
                         BigDecimal ore, BigDecimal costoOrarioLordo,
                         @JsonSetter(contentNulls = Nulls.SET) Map<String, Long> conteggi) {

        DatiSchedaOperatore aDati() {
            if (conteggi == null || conteggi.values().stream().anyMatch(Objects::isNull)) {
                throw errore("conteggi", "Inserisci un oggetto con conteggi interi per categoria");
            }
            return new DatiSchedaOperatore(nome, cognome, luogoNascita, dataNascita, codiceFiscale,
                    qualifica, tipologiaContratto, areaLivello, ore, costoOrarioLordo, conteggi);
        }
    }
}
