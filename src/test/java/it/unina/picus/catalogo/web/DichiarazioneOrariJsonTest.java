package it.unina.picus.catalogo.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.catalogo.api.CatalogoApi.FasciaSettimanale;
import it.unina.picus.catalogo.api.CatalogoApi.OffertaOpt;
import it.unina.picus.shared.DatiJsonNonValidiException;

/**
 * Test di unità dei corpi con cui la OPT dichiara gli orari (#655, criteri 1 e 2), senza contesto Spring.
 *
 * OffertaJson è il corpo della modifica di una sola misura, OfferteJson quello del salvataggio di più misure
 * insieme. Le verifiche riguardano gli errori sul campo giusto, l'abbinamento degli orari per identificativo
 * esatto della misura e l'assenza di qualsiasi riferimento a una OPT diversa da quella autenticata: l'offerta
 * prodotta contiene solo misura, modalità e fasce.
 */
@DisplayName("#655 · Corpi JSON della dichiarazione degli orari")
@Tag("unit")
@Tag("task-655")
class DichiarazioneOrariJsonTest {

    private static final FasciaSettimanale LUNEDI_MATTINA = new FasciaSettimanale(1, "09:00", "11:00");
    private static final FasciaSettimanale LUNEDI_POMERIGGIO = new FasciaSettimanale(1, "14:00", "16:00");
    private static final FasciaSettimanale MERCOLEDI = new FasciaSettimanale(3, "09:15", "11:30");

    @Nested
    @DisplayName("Una sola misura")
    class UnaMisura {

        @Test
        @DisplayName("Modalità e fasce, pausa compresa, passano alla misura del percorso senza essere riordinate")
        void dichiarazioneCompleta() {
            var corpo = new OffertaJson(true, List.of(MERCOLEDI, LUNEDI_POMERIGGIO, LUNEDI_MATTINA));

            OffertaOpt offerta = corpo.perMisura(42L);

            assertThat(offerta.misuraId()).isEqualTo(42L);
            assertThat(offerta.tramiteProfessionista()).isTrue();
            assertThat(offerta.fasce()).containsExactly(MERCOLEDI, LUNEDI_POMERIGGIO, LUNEDI_MATTINA);
        }

        @Test
        @DisplayName("Senza modalità l'errore va su tramiteProfessionista")
        void senzaModalita() {
            assertThatThrownBy(() -> new OffertaJson(null, List.of(LUNEDI_MATTINA)).perMisura(1L))
                .isInstanceOfSatisfying(DatiJsonNonValidiException.class, errore -> assertThat(errore.campi())
                    .containsExactly(Map.entry(OffertaJson.CAMPO, OffertaJson.MESSAGGIO)));
        }

        @Test
        @DisplayName("Togliere l'ultima fascia equivale a un elenco vuoto: errore sul campo fasce con la misura")
        void rimozioneUltimaFascia() {
            for (List<FasciaSettimanale> fasce : Arrays.asList(List.<FasciaSettimanale>of(), null)) {
                assertThatThrownBy(() -> new OffertaJson(false, fasce).perMisura(7L))
                    .isInstanceOfSatisfying(DatiJsonNonValidiException.class, errore -> assertThat(errore.campi())
                        .containsExactly(Map.entry("fasce", "Aggiungi almeno una fascia per la misura 7")));
            }
        }

        @Test
        @DisplayName("Nel salvataggio multiplo lo stesso errore è riferito al campo indicato dal chiamante")
        void campoDegliOrariScelto() {
            assertThatThrownBy(() -> new OffertaJson(false, List.of()).perMisura(7L, "fascePerMisura"))
                .isInstanceOfSatisfying(DatiJsonNonValidiException.class, errore -> assertThat(errore.campi())
                    .containsOnlyKeys("fascePerMisura"));
        }

        @Test
        @DisplayName("Il controllo della modalità precede quello delle fasce")
        void ordineDeiControlli() {
            assertThatThrownBy(() -> new OffertaJson(null, List.of()).perMisura(7L))
                .isInstanceOfSatisfying(DatiJsonNonValidiException.class, errore -> assertThat(errore.campi())
                    .containsOnlyKeys(OffertaJson.CAMPO));
        }
    }

    @Nested
    @DisplayName("Più misure insieme")
    class PiuMisure {

        @Test
        @DisplayName("Due misure salvate insieme ricevono ciascuna i propri orari, abbinati per identificativo")
        void dueMisureConOrariDistinti() {
            var corpo = new OfferteJson(List.of(2L, 1L), false, orari(
                "1", List.of(LUNEDI_MATTINA, LUNEDI_POMERIGGIO),
                "2", List.of(MERCOLEDI)));

            List<OffertaOpt> offerte = corpo.offerte();

            assertThat(offerte).extracting(OffertaOpt::misuraId).containsExactly(2L, 1L);
            assertThat(offerte.get(0).fasce()).containsExactly(MERCOLEDI);
            assertThat(offerte.get(1).fasce()).containsExactly(LUNEDI_MATTINA, LUNEDI_POMERIGGIO);
            assertThat(offerte).allMatch(offerta -> !offerta.tramiteProfessionista());
        }

        @Test
        @DisplayName("Una misura ripetuta produce una sola dichiarazione")
        void misuraRipetuta() {
            var corpo = new OfferteJson(List.of(1L, 1L, 1L), true, orari("1", List.of(LUNEDI_MATTINA)));

            assertThat(corpo.offerte()).singleElement()
                .satisfies(offerta -> assertThat(offerta.misuraId()).isEqualTo(1L));
        }

        @Test
        @DisplayName("Se una misura non ha orari tutto il comando è rifiutato e l'errore nomina quella misura")
        void unaMisuraSenzaOrari() {
            var corpo = new OfferteJson(List.of(1L, 2L), true, orari("1", List.of(LUNEDI_MATTINA)));

            assertThatThrownBy(corpo::offerte)
                .isInstanceOfSatisfying(DatiJsonNonValidiException.class, errore -> assertThat(errore.campi())
                    .containsExactly(Map.entry("fascePerMisura", "Aggiungi almeno una fascia per la misura 2")));
        }

        @Test
        @DisplayName("Una misura con l'elenco degli orari vuoto è trattata come una misura senza orari")
        void elencoVuotoPerUnaMisura() {
            var corpo = new OfferteJson(List.of(1L, 2L), true, orari(
                "1", List.of(LUNEDI_MATTINA), "2", List.of()));

            assertThatThrownBy(corpo::offerte)
                .isInstanceOfSatisfying(DatiJsonNonValidiException.class, errore -> assertThat(errore.campi())
                    .containsExactly(Map.entry("fascePerMisura", "Aggiungi almeno una fascia per la misura 2")));
        }

        @Test
        @DisplayName("Chiavi che non sono l'identificativo esatto di una misura scelta sono rifiutate")
        void chiaviNonEsatte() {
            for (String chiave : List.of("01", " 1", "1.0", "3", "M01")) {
                var corpo = new OfferteJson(List.of(1L), true, orari(chiave, List.of(LUNEDI_MATTINA)));

                assertThatThrownBy(corpo::offerte)
                    .as("chiave %s", chiave)
                    .isInstanceOfSatisfying(DatiJsonNonValidiException.class, errore -> assertThat(errore.campi())
                        .containsExactly(Map.entry("fascePerMisura",
                            "Usa gli identificativi esatti delle misure selezionate")));
            }
        }

        @Test
        @DisplayName("Senza fascePerMisura ogni misura risulta senza orari")
        void senzaMappaDegliOrari() {
            assertThatThrownBy(() -> new OfferteJson(List.of(5L), false, null).offerte())
                .isInstanceOfSatisfying(DatiJsonNonValidiException.class, errore -> assertThat(errore.campi())
                    .containsExactly(Map.entry("fascePerMisura", "Aggiungi almeno una fascia per la misura 5")));
        }

        @Test
        @DisplayName("Senza modalità l'errore resta su tramiteProfessionista anche nel salvataggio multiplo")
        void senzaModalita() {
            var corpo = new OfferteJson(List.of(1L), null, orari("1", List.of(LUNEDI_MATTINA)));

            assertThatThrownBy(corpo::offerte)
                .isInstanceOfSatisfying(DatiJsonNonValidiException.class, errore -> assertThat(errore.campi())
                    .containsOnlyKeys(OffertaJson.CAMPO));
        }

        @Test
        @DisplayName("Elenco delle misure mancante, vuoto, troppo lungo o con un valore nullo: errore sul campo misure")
        void elencoDelleMisureNonValido() {
            var troppe = LongStream.rangeClosed(1, OfferteJson.MASSIMO + 1L).boxed().toList();
            Map<List<Long>, String> casi = new LinkedHashMap<>();
            casi.put(List.of(), OfferteJson.NESSUNA_MISURA);
            casi.put(troppe, OfferteJson.TROPPE_MISURE);
            casi.put(Arrays.asList(1L, null), OfferteJson.MISURE_NON_VALIDE);
            casi.forEach((misure, messaggio) -> assertThatThrownBy(() -> new OfferteJson(misure, true, null).offerte())
                .isInstanceOfSatisfying(DatiJsonNonValidiException.class, errore -> assertThat(errore.campi())
                    .containsExactly(Map.entry("misure", messaggio))));
            assertThatThrownBy(() -> new OfferteJson(null, true, null).misureScelte())
                .isInstanceOfSatisfying(DatiJsonNonValidiException.class, errore -> assertThat(errore.campi())
                    .containsExactly(Map.entry("misure", OfferteJson.NESSUNA_MISURA)));
        }

        @Test
        @DisplayName("Esattamente il massimo di misure è ancora ammesso")
        void massimoAmmesso() {
            var misure = LongStream.rangeClosed(1, OfferteJson.MASSIMO).boxed().toList();

            assertThat(new OfferteJson(misure, true, null).misureScelte()).hasSize(OfferteJson.MASSIMO);
        }

        private static Map<String, List<FasciaSettimanale>> orari(Object... coppie) {
            Map<String, List<FasciaSettimanale>> mappa = new LinkedHashMap<>();
            for (int i = 0; i < coppie.length; i += 2) {
                @SuppressWarnings("unchecked")
                var fasce = (List<FasciaSettimanale>) coppie[i + 1];
                mappa.put((String) coppie[i], fasce);
            }
            return mappa;
        }
    }
}
