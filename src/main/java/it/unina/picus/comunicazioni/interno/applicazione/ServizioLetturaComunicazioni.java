package it.unina.picus.comunicazioni.interno.applicazione;

import java.time.Clock;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoDestinatari;
import it.unina.picus.comunicazioni.interno.dominio.CodaAvvisiEmail;
import it.unina.picus.comunicazioni.interno.dominio.GenereComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.RegoleAccessoComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.RiepilogoLettura;
import it.unina.picus.comunicazioni.interno.dominio.RiepilogoLettura.FiltroLettura;
import it.unina.picus.comunicazioni.interno.dominio.RiepilogoLettura.OrdineLettura;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.shared.ParametriElenco;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/** Lettura delle comunicazioni per il Banco e conteggio delle aperture dal pulsante delle email. */
@Service
class ServizioLetturaComunicazioni implements LetturaComunicazioni {

    private static final Logger LOG = LoggerFactory.getLogger(ServizioLetturaComunicazioni.class);

    static final String CAMPO_MESE = "mese";
    static final String CAMPO_ORDINE = "ordine";

    /** Forma del codice del pulsante: 64 cifre esadecimali, come lo genera il database. */
    private static final Pattern FORMA_CODICE = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern FORMA_MESE = Pattern.compile("\\d{4}-\\d{2}");

    private static final Map<String, TipoDestinatari> DESTINATARI = Arrays.stream(TipoDestinatari.values())
            .collect(Collectors.toUnmodifiableMap(tipo -> tipo.name().toLowerCase(Locale.ROOT), Function.identity()));
    private static final Map<String, GenereComunicazione> GENERE =
            Map.of("comunicazioni", GenereComunicazione.COMUNICAZIONE, "promemoria", GenereComunicazione.PROMEMORIA);
    private static final Map<String, OrdineLettura> ORDINE = Map.of("recenti", OrdineLettura.RECENTI,
            "meno-lette", OrdineLettura.MENO_LETTE, "meno-aperte-email", OrdineLettura.MENO_APERTE_EMAIL);

    private final RiepilogoLettura riepilogo;
    private final CodaAvvisiEmail coda;
    private final Clock clock;

    ServizioLetturaComunicazioni(RiepilogoLettura riepilogo, CodaAvvisiEmail coda, Clock clock) {
        this.riepilogo = riepilogo;
        this.coda = coda;
        this.clock = clock;
    }

    @Override
    public Lettura leggi(IdentitaAutenticata attore, RichiestaLettura richiesta) {
        RegoleAccessoComunicazione.verificaBanco(attore);
        ParametriElenco parametri = new ParametriElenco();
        String testo = parametri.testo(richiesta.testo());
        YearMonth mese = mese(parametri, richiesta.mese());
        TipoDestinatari destinatari = parametri.scelta(NormalizzatoreFiltro.CAMPO_DESTINATARI,
                richiesta.destinatari(), DESTINATARI);
        GenereComunicazione genere = parametri.scelta(NormalizzatoreFiltro.CAMPO_GENERE, richiesta.genere(), GENERE);
        OrdineLettura ordine = parametri.scelta(CAMPO_ORDINE, richiesta.ordine(), ORDINE);
        Paginazione paginazione = parametri.paginazione(richiesta.pagina(), richiesta.dimensione());
        parametri.verifica();
        FiltroLettura filtro = new FiltroLettura(testo, mese, destinatari, genere,
                ordine != null ? ordine : OrdineLettura.RECENTI);
        return new Lettura(riepilogo.leggi(filtro, paginazione), riepilogo.perGenere(filtro), riepilogo.mesi());
    }

    @Override
    public void apertaDallEmail(IdentitaAutenticata attore, UUID comunicazioneId, String codice) {
        if (attore.ruolo() == RuoloUtente.BANCO || codice == null || !FORMA_CODICE.matcher(codice).matches()) {
            return;
        }
        try {
            if (coda.registraClic(comunicazioneId, attore.accountId(), codice, clock.instant())) {
                LOG.debug("Comunicazione aperta dall'email (comunicazioneId={})", comunicazioneId);
            }
        } catch (RuntimeException e) {
            LOG.warn("Apertura dall'email non registrata (comunicazioneId={}, causa={})", comunicazioneId,
                    e.getClass().getSimpleName());
        }
    }

    private static YearMonth mese(ParametriElenco parametri, String valore) {
        if (valore == null || valore.isBlank()) {
            return null;
        }
        if (FORMA_MESE.matcher(valore.strip()).matches()) {
            try {
                return YearMonth.parse(valore.strip());
            } catch (DateTimeParseException e) {
                // Un mese come 2026-13 ha la forma giusta ma non esiste: si segnala come gli altri.
            }
        }
        parametri.segnala(CAMPO_MESE, "Mese non valido");
        return null;
    }
}
