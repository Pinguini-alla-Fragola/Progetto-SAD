package it.unina.picus.monitoraggio;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicReference;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import it.unina.picus.monitoraggio.interno.applicazione.CalendarioMonitoraggio;
import it.unina.picus.monitoraggio.interno.dominio.Trimestre;
import it.unina.picus.shared.OraDiRoma;

/**
 * Calendario del monitoraggio spostabile nel tempo, nel solo contesto delle suite che lo importano: dice quale
 * trimestre è «appena concluso» senza toccare l'orologio di sessioni, registro e finestre delle rettifiche. Senza
 * {@link #dopo} segue l'orologio di sistema; ogni suite lo {@linkplain #ripristina ripristina} dopo ogni test.
 */
public final class CalendarioMonitoraggioDiProva {

    /** Configurazione importata dalle suite: il calendario di prova sostituisce quello dell'applicazione. */
    @TestConfiguration(proxyBeanMethods = false)
    public static class Configurazione {

        @Bean
        CalendarioMonitoraggioDiProva calendarioDelMonitoraggioDiProva() {
            return new CalendarioMonitoraggioDiProva();
        }

        /** Non è un bean {@link Clock}: l'orologio del resto dell'applicazione resta quello di sistema. */
        @Bean
        @Primary
        CalendarioMonitoraggio calendarioDiProva(CalendarioMonitoraggioDiProva prova) {
            return new CalendarioMonitoraggio(new Orologio(Clock.systemUTC(), prova.fermo));
        }
    }

    private final AtomicReference<Instant> fermo = new AtomicReference<>();

    /**
     * Porta il calendario a metà del trimestre che segue, così quello indicato è l'ultimo concluso.
     *
     * @param trimestre trimestre da rendere compilabile
     */
    public void dopo(Trimestre trimestre) {
        Trimestre successivo = trimestre.numero() == 4 ? new Trimestre(trimestre.anno() + 1, 1)
                : new Trimestre(trimestre.anno(), trimestre.numero() + 1);
        LocalDate giorno = LocalDate.of(successivo.anno(), successivo.numero() * 3 - 1, 15);
        fermo.set(giorno.atTime(LocalTime.NOON).atZone(OraDiRoma.FUSO).toInstant());
    }

    /**
     * @param anno anno del trimestre da rendere compilabile
     * @param numero numero del trimestre, da 1 a 4
     */
    public void dopo(int anno, int numero) {
        dopo(new Trimestre(anno, numero));
    }

    /** Torna all'orologio di sistema. */
    public void ripristina() {
        fermo.set(null);
    }

    /** Orologio del solo calendario: l'istante fermato, se c'è, altrimenti quello di sistema. */
    private static final class Orologio extends Clock {

        private final Clock sistema;
        private final AtomicReference<Instant> fermo;

        private Orologio(Clock sistema, AtomicReference<Instant> fermo) {
            this.sistema = sistema;
            this.fermo = fermo;
        }

        @Override
        public Instant instant() {
            Instant istante = fermo.get();
            return istante == null ? sistema.instant() : istante;
        }

        @Override
        public ZoneId getZone() {
            return sistema.getZone();
        }

        @Override
        public Clock withZone(ZoneId zona) {
            return new Orologio(sistema.withZone(zona), fermo);
        }
    }
}
