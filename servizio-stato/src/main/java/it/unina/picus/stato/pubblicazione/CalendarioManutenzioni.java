package it.unina.picus.stato.pubblicazione;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import it.unina.picus.stato.pubblicazione.StatoPubblico.Manutenzione;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Pubblica le finestre annunciate dall'operatore nel file manutenzioni.json accanto allo storico. */
@Component
class CalendarioManutenzioni {
    private static final Logger LOG = LoggerFactory.getLogger(CalendarioManutenzioni.class);
    private final Path file;
    private final JsonMapper json;
    private List<Manutenzione> finestre = List.of();

    CalendarioManutenzioni(@Value("${stato.archivio:${user.home}/.picus/stato/giorni.json}") Path giornaliero,
                           JsonMapper json) {
        this.file = giornaliero.resolveSibling("manutenzioni.json");
        this.json = json;
    }

    List<Manutenzione> pubblica(Instant adesso, Instant dal, List<String> attivi) {
        try {
            List<Manutenzione> nuove = json.readerFor(new TypeReference<List<Manutenzione>>() {})
                    .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readValue(Files.readAllBytes(file));
            var identificativi = new HashSet<String>();
            if (nuove == null || nuove.stream().anyMatch(m -> m == null || m.id() == null || m.id().isBlank()
                    || !identificativi.add(m.id()) || m.titolo() == null || m.titolo().isBlank()
                    || m.inizio() == null || m.fine() == null || !m.fine().isAfter(m.inizio())
                    || m.componenti() == null || !attivi.containsAll(m.componenti())
                    || (m.aggiornamenti() != null && m.aggiornamenti().stream()
                            .anyMatch(a -> a == null || a.pubblicatoIl() == null || a.testo() == null)))) {
                throw new IOException("Calendario non valido");
            }
            finestre = nuove;
        } catch (NoSuchFileException assente) {
            finestre = List.of();
        } catch (IOException | JacksonException e) {
            LOG.warn("Calendario manutenzioni illeggibile. Resta in uso l'ultima lettura valida.", e);
        }
        return finestre.stream().filter(m -> !m.fine().isBefore(dal))
                .map(m -> new Manutenzione(m.id(), m.titolo(), m.motivo(), m.componenti(), m.inizio(), m.fine(),
                        m.fusoOrario() == null ? "Europe/Rome" : m.fusoOrario(),
                        adesso.isBefore(m.inizio()) ? "PROGRAMMATA" : adesso.isBefore(m.fine()) ? "IN_CORSO" : "CONCLUSA",
                        m.aggiornamenti() == null ? List.of() : m.aggiornamenti())).toList();
    }
}
