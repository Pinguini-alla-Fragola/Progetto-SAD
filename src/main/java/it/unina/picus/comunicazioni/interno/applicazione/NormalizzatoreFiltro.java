package it.unina.picus.comunicazioni.interno.applicazione;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoDestinatari;
import it.unina.picus.comunicazioni.interno.dominio.FiltroComunicazioni;
import it.unina.picus.comunicazioni.interno.dominio.FiltroComunicazioni.FiltroAllegati;
import it.unina.picus.comunicazioni.interno.dominio.FiltroComunicazioni.FiltroRicezione;
import it.unina.picus.comunicazioni.interno.dominio.GenereComunicazione;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.shared.ParametriElenco;

/**
 * Trasforma la ricerca ricevuta dalla pagina in un filtro controllato, con le regole comuni degli elenchi
 * ({@link ParametriElenco}). Un valore che manca vuol dire «nessun filtro»; un valore sbagliato non viene ignorato ma
 * segnalato sul suo parametro, senza ripeterlo nel messaggio.
 */
final class NormalizzatoreFiltro {

    static final String CAMPO_DESTINATARI = "destinatari";
    static final String CAMPO_ALLEGATI = "allegati";
    static final String CAMPO_RICEZIONE = "ricezione";
    static final String CAMPO_GENERE = "genere";

    private static final Map<String, TipoDestinatari> DESTINATARI = Arrays.stream(TipoDestinatari.values())
            .collect(Collectors.toUnmodifiableMap(tipo -> tipo.name().toLowerCase(Locale.ROOT), Function.identity()));
    private static final Map<String, FiltroAllegati> ALLEGATI =
            Map.of("con", FiltroAllegati.CON, "senza", FiltroAllegati.SENZA);
    private static final Map<String, FiltroRicezione> RICEZIONE =
            Map.of("confermata", FiltroRicezione.CONFERMATA, "da-confermare", FiltroRicezione.DA_CONFERMARE);
    private static final Map<String, GenereComunicazione> GENERE =
            Map.of("comunicazioni", GenereComunicazione.COMUNICAZIONE, "promemoria", GenereComunicazione.PROMEMORIA);

    /**
     * Filtro e pagina da leggere.
     *
     * @param filtro ricerca e filtri
     * @param paginazione pagina chiesta
     */
    record ElencoRichiesto(FiltroComunicazioni filtro, Paginazione paginazione) {}

    private NormalizzatoreFiltro() {
    }

    /**
     * Controlla e converte la ricerca.
     *
     * @param richiesta valori ricevuti dalla pagina; {@code null} vale come nessun filtro
     * @return filtro e pagina da usare
     * @throws it.unina.picus.shared.ParametriElencoNonValidiException se un valore non è ammesso
     */
    static ElencoRichiesto normalizza(RichiestaElenco richiesta) {
        RichiestaElenco valori = richiesta != null ? richiesta
                : new RichiestaElenco(null, null, null, null, null, null, null);
        ParametriElenco parametri = new ParametriElenco();
        String testo = parametri.testo(valori.testo());
        TipoDestinatari destinatari = parametri.scelta(CAMPO_DESTINATARI, valori.destinatari(), DESTINATARI);
        FiltroAllegati allegati = qualsiasi(parametri.scelta(CAMPO_ALLEGATI, valori.allegati(), ALLEGATI),
                FiltroAllegati.QUALSIASI);
        FiltroRicezione ricezione = qualsiasi(parametri.scelta(CAMPO_RICEZIONE, valori.ricezione(), RICEZIONE),
                FiltroRicezione.QUALSIASI);
        GenereComunicazione genere = parametri.scelta(CAMPO_GENERE, valori.genere(), GENERE);
        Paginazione paginazione = parametri.paginazione(valori.pagina(), valori.dimensione());
        parametri.verifica();
        return new ElencoRichiesto(new FiltroComunicazioni(testo, destinatari, allegati, ricezione, genere),
                paginazione);
    }

    private static <T> T qualsiasi(T scelta, T qualsiasi) {
        return scelta != null ? scelta : qualsiasi;
    }
}
