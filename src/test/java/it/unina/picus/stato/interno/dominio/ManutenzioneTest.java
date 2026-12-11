package it.unina.picus.stato.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import it.unina.picus.stato.api.OperazioneNonConsentitaException;
import it.unina.picus.stato.api.StatoPubblico.Aggiornamento;
import it.unina.picus.stato.api.StatoPubblico.StatoManutenzione;

/**
 * #309 · Test di unità del dominio di una manutenzione programmata (#307): stato calcolato dalla finestra, regole di
 * pubblicazione (tolleranza di 5 minuti sull'inizio, durata massima di 7 giorni), modifica consentita solo prima
 * dell'inizio o, durante l'intervento, solo sulla fine, chiusura che porta la manutenzione nello storico e forma
 * pubblicata con il fuso orario. L'ora è sempre passata come parametro: nessuna dipendenza dall'orologio di sistema.
 */
@Tag("task-309")
@Tag("unit")
@DisplayName("#309 · Manutenzione programmata: stato, finestra, modifica e chiusura")
class ManutenzioneTest {
    private static final Instant ORA = Instant.parse("2026-12-10T20:00:00Z");
    private static final Instant INIZIO = ORA.plus(Duration.ofHours(2));
    private static final Instant FINE = INIZIO.plus(Duration.ofHours(1));
    private static final List<String> PICUS = List.of("picus");

    private static Manutenzione programmata() {
        return Manutenzione.programma("man-1", "Aggiornamento database", "Nuova versione", PICUS, INIZIO, FINE, ORA);
    }

    /** Manutenzione già nella finestra all'istante ORA: iniziata 10 minuti prima, finisce tra 50 minuti. */
    private static Manutenzione inCorso() {
        return new Manutenzione("man-2", "Migrazione", "Spostamento dei dati", PICUS,
            ORA.minus(Duration.ofMinutes(10)), ORA.plus(Duration.ofMinutes(50)), List.of());
    }

    @Nested
    @DisplayName("Stato calcolato dalla finestra")
    class Stato {

        @ParameterizedTest(name = "{0} rispetto alla finestra: {1}")
        @CsvSource({
            "un secondo prima dell'inizio,    -1, PROGRAMMATA",
            "esattamente all'inizio,          0,  IN_CORSO",
            "un secondo prima della fine,     3599, IN_CORSO",
            "esattamente alla fine,           3600, CONCLUSA",
            "un'ora dopo la fine,             7200, CONCLUSA"
        })
        @DisplayName("Lo stato dipende solo dall'istante: l'inizio è incluso, la fine esclusa")
        void statoAiConfini(String descrizione, long secondiDallInizio, StatoManutenzione atteso) {
            assertThat(programmata().stato(INIZIO.plusSeconds(secondiDallInizio))).isEqualTo(atteso);
        }

        @Test
        @DisplayName("La stessa manutenzione cambia stato da sola con il passare del tempo, senza essere modificata")
        void cambiaDaSola() {
            var manutenzione = programmata();

            assertThat(List.of(manutenzione.stato(ORA), manutenzione.stato(INIZIO), manutenzione.stato(FINE)))
                .containsExactly(StatoManutenzione.PROGRAMMATA, StatoManutenzione.IN_CORSO,
                    StatoManutenzione.CONCLUSA);
        }
    }

    @Nested
    @DisplayName("Pubblicazione")
    class Pubblicazione {

        @Test
        @DisplayName("Una manutenzione valida conserva servizi, motivo e finestra, senza aggiornamenti")
        void valida() {
            var manutenzione = programmata();

            assertThat(manutenzione.id()).isEqualTo("man-1");
            assertThat(manutenzione.componenti()).isEqualTo(PICUS);
            assertThat(manutenzione.motivo()).isEqualTo("Nuova versione");
            assertThat(manutenzione.inizio()).isEqualTo(INIZIO);
            assertThat(manutenzione.fine()).isEqualTo(FINE);
            assertThat(manutenzione.aggiornamenti()).isEmpty();
        }

        @Test
        @DisplayName("Testi ripuliti dagli spazi ai bordi e servizi ripetuti contati una volta")
        void normalizzazione() {
            var manutenzione = Manutenzione.programma("man-1", "  Titolo  ", " Motivo ",
                List.of("picus", "oscuratore", "picus"), INIZIO, FINE, ORA);

            assertThat(manutenzione.titolo()).isEqualTo("Titolo");
            assertThat(manutenzione.motivo()).isEqualTo("Motivo");
            assertThat(manutenzione.componenti()).containsExactly("picus", "oscuratore");
        }

        @Test
        @DisplayName("Inizio nel passato entro la tolleranza di 5 minuti: accettato, ed è subito in corso")
        void inizioEntroTolleranza() {
            var manutenzione = Manutenzione.programma("man-1", "Titolo", "Motivo", PICUS,
                ORA.minus(Manutenzione.TOLLERANZA_INIZIO), FINE, ORA);

            assertThat(manutenzione.stato(ORA)).isEqualTo(StatoManutenzione.IN_CORSO);
        }

        @Test
        @DisplayName("Inizio nel passato oltre la tolleranza di 5 minuti: rifiutato")
        void inizioOltreTolleranza() {
            var inizio = ORA.minus(Manutenzione.TOLLERANZA_INIZIO).minusSeconds(1);

            assertThatThrownBy(() -> Manutenzione.programma("man-1", "Titolo", "Motivo", PICUS, inizio, FINE, ORA))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("passato");
        }

        @Test
        @DisplayName("Durata di esattamente 7 giorni: accettata")
        void durataMassima() {
            var manutenzione = Manutenzione.programma("man-1", "Titolo", "Motivo", PICUS, INIZIO,
                INIZIO.plus(Manutenzione.DURATA_MASSIMA), ORA);

            assertThat(Duration.between(manutenzione.inizio(), manutenzione.fine())).isEqualTo(Duration.ofDays(7));
        }

        @Test
        @DisplayName("Durata oltre 7 giorni: rifiutata")
        void oltreDurataMassima() {
            var fine = INIZIO.plus(Manutenzione.DURATA_MASSIMA).plusSeconds(1);

            assertThatThrownBy(() -> Manutenzione.programma("man-1", "Titolo", "Motivo", PICUS, INIZIO, fine, ORA))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("7 giorni");
        }

        @Test
        @DisplayName("Fine uguale all'inizio: rifiutata, una manutenzione pubblicata deve avere una durata")
        void senzaDurata() {
            assertThatThrownBy(() -> Manutenzione.programma("man-1", "Titolo", "Motivo", PICUS, INIZIO, INIZIO, ORA))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("successiva");
        }

        @Test
        @DisplayName("Fine prima dell'inizio: rifiutata")
        void fineAntecedente() {
            assertThatThrownBy(() -> Manutenzione.programma("man-1", "Titolo", "Motivo", PICUS, FINE, INIZIO, ORA))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("precedere");
        }

        @Test
        @DisplayName("Inizio o fine mancanti: rifiutati")
        void dateMancanti() {
            assertThatThrownBy(() -> Manutenzione.programma("man-1", "Titolo", "Motivo", PICUS, null, FINE, ORA))
                .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> Manutenzione.programma("man-1", "Titolo", "Motivo", PICUS, INIZIO, null, ORA))
                .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("Senza servizi interessati: rifiutata")
        void senzaServizi() {
            assertThatThrownBy(() -> Manutenzione.programma("man-1", "Titolo", "Motivo", List.of(), INIZIO, FINE, ORA))
                .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> Manutenzione.programma("man-1", "Titolo", "Motivo", null, INIZIO, FINE, ORA))
                .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("Motivo vuoto o oltre 500 caratteri: rifiutato; di 500 caratteri: accettato")
        void lunghezzaMotivo() {
            String massimo = "m".repeat(Manutenzione.LUNGHEZZA_MOTIVO);

            assertThat(Manutenzione.programma("man-1", "Titolo", massimo, PICUS, INIZIO, FINE, ORA).motivo())
                .hasSize(500);
            assertThatThrownBy(() -> Manutenzione.programma("man-1", "Titolo", massimo + "m", PICUS, INIZIO, FINE, ORA))
                .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> Manutenzione.programma("man-1", "Titolo", "   ", PICUS, INIZIO, FINE, ORA))
                .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("Titolo con caratteri di controllo: rifiutato")
        void titoloSuPiuRighe() {
            assertThatThrownBy(() -> Manutenzione.programma("man-1", "Riga\nseconda", "Motivo", PICUS, INIZIO, FINE, ORA))
                .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("Modifica")
    class Modifica {

        @Test
        @DisplayName("Prima dell'inizio si cambia tutto: titolo, motivo, servizi e finestra")
        void primaDellInizio() {
            var originale = programmata();
            var nuovoInizio = INIZIO.plus(Duration.ofDays(1));

            var modificata = originale.modifica("Nuovo titolo", "Nuovo motivo", List.of("oscuratore", "picus"),
                nuovoInizio, nuovoInizio.plus(Duration.ofHours(3)), ORA);

            assertThat(modificata.id()).isEqualTo(originale.id());
            assertThat(modificata.titolo()).isEqualTo("Nuovo titolo");
            assertThat(modificata.motivo()).isEqualTo("Nuovo motivo");
            assertThat(modificata.componenti()).containsExactly("oscuratore", "picus");
            assertThat(modificata.inizio()).isEqualTo(nuovoInizio);
            assertThat(modificata.fine()).isEqualTo(nuovoInizio.plus(Duration.ofHours(3)));
            assertThat(originale.titolo()).as("la manutenzione originale non cambia").isEqualTo("Aggiornamento database");
        }

        @Test
        @DisplayName("Prima dell'inizio valgono ancora le regole di pubblicazione: inizio nel passato e durata")
        void primaDellInizioRegole() {
            var originale = programmata();

            assertThatThrownBy(() -> originale.modifica("T", "M", PICUS, ORA.minus(Duration.ofHours(1)), FINE, ORA))
                .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> originale.modifica("T", "M", PICUS, INIZIO, INIZIO.plus(Duration.ofDays(8)), ORA))
                .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("Durante l'intervento si può allungare la fine")
        void allungaDurante() {
            var corrente = inCorso();
            var nuovaFine = corrente.fine().plus(Duration.ofHours(1));

            var modificata = corrente.modifica(corrente.titolo(), corrente.motivo(), corrente.componenti(),
                corrente.inizio(), nuovaFine, ORA);

            assertThat(modificata.fine()).isEqualTo(nuovaFine);
            assertThat(modificata.stato(ORA)).isEqualTo(StatoManutenzione.IN_CORSO);
        }

        @Test
        @DisplayName("Durante l'intervento si può accorciare la fine, purché resti nel futuro")
        void accorciaDurante() {
            var corrente = inCorso();

            var modificata = corrente.modifica(corrente.titolo(), corrente.motivo(), corrente.componenti(),
                corrente.inizio(), ORA.plusSeconds(1), ORA);

            assertThat(modificata.fine()).isEqualTo(ORA.plusSeconds(1));
            assertThatThrownBy(() -> corrente.modifica(corrente.titolo(), corrente.motivo(), corrente.componenti(),
                corrente.inizio(), ORA, ORA)).isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("Durante l'intervento la fine non può portare la durata oltre 7 giorni")
        void allungaOltreLimite() {
            var corrente = inCorso();
            var oltre = corrente.inizio().plus(Duration.ofDays(7)).plusSeconds(1);

            assertThatThrownBy(() -> corrente.modifica(corrente.titolo(), corrente.motivo(), corrente.componenti(),
                corrente.inizio(), oltre, ORA)).isInstanceOf(IllegalArgumentException.class);
        }

        @ParameterizedTest(name = "cambia {0}")
        @CsvSource({"titolo", "motivo", "servizi", "inizio"})
        @DisplayName("Durante l'intervento cambiare altro che la fine non è consentito")
        void altroDurante(String campo) {
            var c = inCorso();
            var fine = c.fine().plus(Duration.ofMinutes(30));

            assertThatThrownBy(() -> {
                switch (campo) {
                    case "titolo" -> c.modifica("Altro titolo", c.motivo(), c.componenti(), c.inizio(), fine, ORA);
                    case "motivo" -> c.modifica(c.titolo(), "Altro motivo", c.componenti(), c.inizio(), fine, ORA);
                    case "servizi" -> c.modifica(c.titolo(), c.motivo(), List.of("oscuratore"), c.inizio(), fine, ORA);
                    default -> c.modifica(c.titolo(), c.motivo(), c.componenti(), c.inizio().plusSeconds(60), fine, ORA);
                }
            }).isInstanceOf(OperazioneNonConsentitaException.class).hasMessageContaining("solo la fine");
        }

        @Test
        @DisplayName("Dopo la fine non si modifica più nulla: lo storico resta fisso")
        void dopoLaFine() {
            var conclusa = programmata();
            var dopo = FINE.plusSeconds(1);

            assertThatThrownBy(() -> conclusa.modifica("T", "M", PICUS, dopo.plus(Duration.ofDays(1)),
                dopo.plus(Duration.ofDays(2)), dopo))
                .isInstanceOf(OperazioneNonConsentitaException.class).hasMessageContaining("conclusa");
        }
    }

    @Nested
    @DisplayName("Aggiornamenti")
    class Aggiornamenti {

        @Test
        @DisplayName("Un aggiornamento si aggiunge in coda con l'ora di pubblicazione, senza toccare la finestra")
        void inCoda() {
            var prima = programmata().aggiorna("Primo", ORA);
            var seconda = prima.aggiorna("  Secondo  ", ORA.plusSeconds(60));

            assertThat(seconda.aggiornamenti()).containsExactly(new Aggiornamento(ORA, "Primo"),
                new Aggiornamento(ORA.plusSeconds(60), "Secondo"));
            assertThat(seconda.inizio()).isEqualTo(INIZIO);
            assertThat(seconda.fine()).isEqualTo(FINE);
            assertThat(prima.aggiornamenti()).as("la versione precedente non cambia").hasSize(1);
        }

        @Test
        @DisplayName("Una manutenzione conclusa non riceve aggiornamenti")
        void conclusa() {
            assertThatThrownBy(() -> programmata().aggiorna("Tardivo", FINE))
                .isInstanceOf(OperazioneNonConsentitaException.class);
        }

        @Test
        @DisplayName("Oltre 100 aggiornamenti l'operazione non è consentita")
        void limite() {
            var piena = IntStream.range(0, 100).boxed().reduce(programmata(),
                (m, i) -> m.aggiorna("Nota " + i, ORA), (a, b) -> b);

            assertThat(piena.aggiornamenti()).hasSize(100);
            assertThatThrownBy(() -> piena.aggiorna("Nota 101", ORA))
                .isInstanceOf(OperazioneNonConsentitaException.class);
        }

        @Test
        @DisplayName("Un aggiornamento vuoto è rifiutato")
        void vuoto() {
            assertThatThrownBy(() -> programmata().aggiorna(" ", ORA)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("Chiusura e storico")
    class Chiusura {

        @Test
        @DisplayName("Chiudere una manutenzione in corso porta la fine ad adesso: diventa conclusa, l'inizio resta")
        void inCorsoDiventaConclusa() {
            var corrente = inCorso();

            var chiusa = corrente.chiudi(null, ORA);

            assertThat(chiusa.inizio()).isEqualTo(corrente.inizio());
            assertThat(chiusa.fine()).isEqualTo(ORA);
            assertThat(chiusa.stato(ORA)).isEqualTo(StatoManutenzione.CONCLUSA);
            assertThat(chiusa.aggiornamenti()).isEmpty();
        }

        @Test
        @DisplayName("Chiudere una manutenzione non iniziata la annulla: conclusa subito, senza durata")
        void annullamento() {
            var chiusa = programmata().chiudi("Rinviata", ORA);

            assertThat(chiusa.inizio()).isEqualTo(ORA);
            assertThat(chiusa.fine()).isEqualTo(ORA);
            assertThat(chiusa.stato(ORA)).isEqualTo(StatoManutenzione.CONCLUSA);
            assertThat(chiusa.aggiornamenti()).containsExactly(new Aggiornamento(ORA, "Rinviata"));
        }

        @Test
        @DisplayName("Il messaggio finale chiude la cronologia; un messaggio vuoto non si aggiunge")
        void messaggioFinale() {
            var aggiornata = inCorso().aggiorna("Avvio", ORA.minus(Duration.ofMinutes(9)));

            assertThat(aggiornata.chiudi("Completata", ORA).aggiornamenti()).extracting(Aggiornamento::testo)
                .containsExactly("Avvio", "Completata");
            assertThat(aggiornata.chiudi("  ", ORA).aggiornamenti()).extracting(Aggiornamento::testo)
                .containsExactly("Avvio");
        }

        @Test
        @DisplayName("Una manutenzione già conclusa non si chiude di nuovo")
        void giaConclusa() {
            var chiusa = inCorso().chiudi(null, ORA);

            assertThatThrownBy(() -> chiusa.chiudi("Di nuovo", ORA.plusSeconds(1)))
                .isInstanceOf(OperazioneNonConsentitaException.class);
        }
    }

    @Nested
    @DisplayName("Forma pubblicata")
    class FormaPubblica {

        @Test
        @DisplayName("I dati pubblici riportano servizi, motivo, finestra, fuso Europe/Rome e stato all'istante")
        void campiPubblici() {
            var manutenzione = programmata().aggiorna("Confermata", ORA);

            var pubblica = manutenzione.pubblico(ORA);

            assertThat(pubblica.id()).isEqualTo("man-1");
            assertThat(pubblica.titolo()).isEqualTo("Aggiornamento database");
            assertThat(pubblica.motivo()).isEqualTo("Nuova versione");
            assertThat(pubblica.componenti()).isEqualTo(PICUS);
            assertThat(pubblica.inizio()).isEqualTo(INIZIO);
            assertThat(pubblica.fine()).isEqualTo(FINE);
            assertThat(pubblica.fusoOrario()).isEqualTo("Europe/Rome");
            assertThat(pubblica.stato()).isEqualTo("PROGRAMMATA");
            assertThat(pubblica.aggiornamenti()).containsExactly(new Aggiornamento(ORA, "Confermata"));
        }

        @Test
        @DisplayName("Lo stato pubblicato segue l'istante della lettura")
        void statoAllaLettura() {
            var manutenzione = programmata();

            assertThat(manutenzione.pubblico(INIZIO).stato()).isEqualTo("IN_CORSO");
            assertThat(manutenzione.pubblico(FINE).stato()).isEqualTo("CONCLUSA");
        }

        @Test
        @DisplayName("Il fuso di riferimento è quello italiano")
        void fuso() {
            assertThat(Manutenzione.FUSO.getId()).isEqualTo("Europe/Rome");
        }
    }
}
