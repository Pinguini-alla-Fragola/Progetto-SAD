package it.unina.picus.richieste.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.RichiesteApi.AmbitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.ErogatoreCandidato;
import it.unina.picus.richieste.api.RichiesteApi.EsitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;
import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;

/**
 * Regole di dominio dietro la mappa e l'elenco degli erogatori compatibili, collaudate per la technical task #277
 * (user story #253) sul codice integrato dalla PR #250.
 *
 * Le regole sono quelle che il server applica qualunque cosa mostri il browser: in quali stati la pratica espone i
 * candidati, quale azione ammette ciascuno stato dell'opzione (compatibile, contatto in attesa, disponibilità
 * confermata, diniego, contatto ritirato) e quando si sblocca il Centro PICUS a distanza se mancano gli erogatori
 * locali. Non usa database né Spring: pratica e ricerca si costruiscono in memoria.
 */
@Tag("unit")
@Tag("task-277")
@DisplayName("Regole di dominio della mappa degli erogatori compatibili (#277, US #253)")
class MappaErogatoriRegoleTest {

    private static final Instant INVIO = Instant.parse("2026-12-01T09:00:00Z");

    private final RichiestaDiMisura presa = richiesta(StatoRichiesta.PRESA_IN_CARICO);

    @Nested
    @DisplayName("Punti 1 e 3: stati in cui il Banco consulta i candidati")
    class ConsultazioneCandidati {

        @ParameterizedTest(name = "in {0}")
        @EnumSource(value = StatoRichiesta.class, names = {"CREATA", "PRESA_IN_CARICO"})
        @DisplayName("In Creata (sola lettura) e in Presa in carico i candidati sono consultabili")
        void consultabiliPrimaEDuranteLaRicerca(StatoRichiesta stato) {
            assertThatNoException().isThrownBy(() -> richiesta(stato).verificaCandidatiConsultabili());
        }

        @ParameterizedTest(name = "in {0}")
        @EnumSource(value = StatoRichiesta.class, names = {"CREATA", "PRESA_IN_CARICO"},
            mode = EnumSource.Mode.EXCLUDE)
        @DisplayName("Dopo la ricerca, assegnata, confermata o chiusa, la pratica non espone più i candidati")
        void nonConsultabiliDopoLaRicerca(StatoRichiesta stato) {
            var richiesta = richiesta(stato);

            assertThatThrownBy(richiesta::verificaCandidatiConsultabili)
                .isInstanceOf(ConflittoRichiestaException.class);
        }

        @Test
        @DisplayName("In Creata i candidati si vedono ma nessuno si può interpellare")
        void creataInSolaLettura() {
            var creata = richiesta(StatoRichiesta.CREATA);
            var locale = locale(TipoErogatore.OPT);
            var ricerca = ricerca(List.of(locale));

            assertThatNoException().isThrownBy(creata::verificaCandidatiConsultabili);
            assertThatThrownBy(() -> creata.verificaInterpello(locale.accountId(), locale.ambito(), ricerca))
                .isInstanceOf(ConflittoRichiestaException.class);
        }
    }

    @Nested
    @DisplayName("Punto 2: l'azione ammessa segue lo stato dell'opzione")
    class AzioneCoerenteConLoStato {

        @Test
        @DisplayName("Candidato compatibile mai contattato: si può chiedere la disponibilità, non assegnare")
        void compatibileSiInterpella() {
            var opt = locale(TipoErogatore.OPT);
            var ricerca = ricerca(List.of(opt));

            assertThatNoException().isThrownBy(() -> presa.verificaInterpello(opt.accountId(), opt.ambito(), ricerca));
            assertThat(ricerca.ultimoPer(opt.accountId(), opt.ambito())).isEmpty();
            // Una disponibilità che lo storico della pratica non registra non basta per assegnare.
            var nonRegistrata = contatto(opt, EsitoContatto.DISPONIBILE);
            assertThatThrownBy(() -> presa.assegna(nonRegistrata, ricerca))
                .isInstanceOf(ConflittoRichiestaException.class);
        }

        @Test
        @DisplayName("Contatto in attesa: non si chiede a nessun altro, né di nuovo allo stesso, e non si assegna")
        void attesaBloccaInterpelliEAssegnazioni() {
            var inAttesa = locale(TipoErogatore.INTERNO_BANCO);
            var altro = limitrofo(TipoErogatore.OPT);
            var giaDisponibile = locale(TipoErogatore.ESTERNO_PAGATO_BANCO);
            var disponibile = contatto(giaDisponibile, EsitoContatto.DISPONIBILE);
            var ricerca = ricerca(List.of(inAttesa, altro, giaDisponibile),
                disponibile, contatto(inAttesa, EsitoContatto.IN_ATTESA));

            assertThat(ricerca.contattoInAttesa()).isTrue();
            assertThatThrownBy(() -> presa.verificaInterpello(altro.accountId(), altro.ambito(), ricerca))
                .isInstanceOf(ConflittoRichiestaException.class)
                .hasMessage(BloccoRicerca.CONTATTO_IN_ATTESA.messaggio());
            assertThatThrownBy(() -> presa.verificaInterpello(inAttesa.accountId(), inAttesa.ambito(), ricerca))
                .isInstanceOf(ConflittoRichiestaException.class)
                .hasMessage(BloccoRicerca.CONTATTO_IN_ATTESA.messaggio());
            assertThatThrownBy(() -> presa.assegna(disponibile, ricerca))
                .isInstanceOf(ConflittoRichiestaException.class)
                .hasMessage(BloccoRicerca.CONTATTO_IN_ATTESA.messaggio());
        }

        @Test
        @DisplayName("Disponibilità confermata: l'assegnazione porta la pratica In programmazione con quell'opzione")
        void disponibileSiAssegna() {
            var opt = limitrofo(TipoErogatore.OPT);
            var disponibile = contatto(opt, EsitoContatto.DISPONIBILE);

            var assegnata = presa.assegna(disponibile, ricerca(List.of(opt), disponibile));

            assertThat(assegnata.stato()).isEqualTo(StatoRichiesta.IN_PROGRAMMAZIONE);
            assertThat(assegnata.erogatoreId()).isEqualTo(opt.accountId());
            assertThat(assegnata.erogatoreAmbito()).isEqualTo(AmbitoContatto.COMUNE_LIMITROFO);
        }

        @Test
        @DisplayName("Diniego: non si assegna, ma si può chiedere di nuovo alla stessa opzione")
        void diniegoSiRichiedeNonSiAssegna() {
            var operatore = locale(TipoErogatore.INTERNO_BANCO);
            var diniego = contatto(operatore, EsitoContatto.NON_DISPONIBILE);
            var ricerca = ricerca(List.of(operatore), diniego);

            assertThatThrownBy(() -> presa.assegna(diniego, ricerca)).isInstanceOf(ConflittoRichiestaException.class);
            assertThatNoException().isThrownBy(
                () -> presa.verificaInterpello(operatore.accountId(), operatore.ambito(), ricerca));
        }

        @Test
        @DisplayName("Contatto ritirato: l'erogatore esce dai candidati e non si interpella né si assegna più")
        void ritiratoEscluso() {
            var ritirato = locale(TipoErogatore.OPT);
            var restante = limitrofo(TipoErogatore.INTERNO_BANCO);
            var ricerca = ricerca(List.of(ritirato, restante), contatto(ritirato, EsitoContatto.RITIRATO));

            assertThat(ricerca.compatibili()).containsExactly(restante);
            assertThatThrownBy(() -> presa.verificaInterpello(ritirato.accountId(), ritirato.ambito(), ricerca))
                .isInstanceOf(ConflittoRichiestaException.class);
            assertThatNoException().isThrownBy(
                () -> presa.verificaInterpello(restante.accountId(), restante.ambito(), ricerca));
        }

        @Test
        @DisplayName("Opzione fuori dai candidati: lo stesso erogatore in un ambito diverso non è interpellabile")
        void ambitoDiversoNonCompatibile() {
            var opt = limitrofo(TipoErogatore.OPT);
            var ricerca = ricerca(List.of(opt));

            assertThatThrownBy(() -> presa.verificaInterpello(opt.accountId(), AmbitoContatto.STESSO_COMUNE, ricerca))
                .isInstanceOf(DatiRichiestaNonValidiException.class);
            assertThatThrownBy(() -> presa.verificaInterpello(UUID.randomUUID(), AmbitoContatto.STESSO_COMUNE,
                ricerca)).isInstanceOf(DatiRichiestaNonValidiException.class);
        }
    }

    @Nested
    @DisplayName("Punto 3: pratica senza candidati locali, con e senza opzione a distanza")
    class SenzaCandidatiLocali {

        @Test
        @DisplayName("Solo il Centro PICUS a distanza: si interpella subito, senza blocchi")
        void soloDistanzaSubitoInterpellabile() {
            var centro = distanza();
            var ricerca = ricerca(List.of(centro));

            assertThat(ricerca.localiEsauriti()).isTrue();
            assertThat(ricerca.bloccoInterpelloADistanza()).isEmpty();
            assertThatNoException().isThrownBy(
                () -> presa.verificaInterpello(centro.accountId(), centro.ambito(), ricerca));
            assertThat(ricerca.bloccoRifiuto()).contains(BloccoRicerca.OPZIONI_DA_VALUTARE);
        }

        @Test
        @DisplayName("Nessun candidato né a distanza: non c'è nulla da interpellare e il rifiuto è possibile")
        void nessunaOpzione() {
            var ricerca = ricerca(List.of());

            assertThat(ricerca.compatibili()).isEmpty();
            assertThat(ricerca.opzioniEsaurite()).isTrue();
            assertThat(ricerca.bloccoRifiuto()).isEmpty();
            assertThatNoException().isThrownBy(() -> presa.rifiuta(ricerca));
        }

        @Test
        @DisplayName("Con un locale ancora da sentire il Centro PICUS a distanza resta bloccato")
        void localeDaSentireBloccaDistanza() {
            var opt = locale(TipoErogatore.OPT);
            var centro = distanza();
            var ricerca = ricerca(List.of(opt, centro));

            assertThat(ricerca.bloccoInterpelloADistanza()).contains(BloccoRicerca.LOCALI_DA_VALUTARE);
            assertThatThrownBy(() -> presa.verificaInterpello(centro.accountId(), centro.ambito(), ricerca))
                .isInstanceOf(ConflittoRichiestaException.class)
                .hasMessage(BloccoRicerca.LOCALI_DA_VALUTARE.messaggio());
        }

        @Test
        @DisplayName("Una disponibilità locale confermata tiene bloccata la distanza anche dopo altri dinieghi")
        void disponibilitaLocaleTieneBloccataDistanza() {
            var disponibile = locale(TipoErogatore.OPT);
            var diniego = limitrofo(TipoErogatore.INTERNO_BANCO);
            var centro = distanza();
            var ricerca = ricerca(List.of(disponibile, diniego, centro),
                contatto(disponibile, EsitoContatto.DISPONIBILE), contatto(diniego, EsitoContatto.NON_DISPONIBILE));

            assertThat(ricerca.bloccoInterpelloADistanza()).contains(BloccoRicerca.LOCALI_DA_VALUTARE);
        }

        @Test
        @DisplayName("Dopo il diniego di tutti i locali la distanza si sblocca")
        void dinieghiLocaliSbloccanoDistanza() {
            var opt = locale(TipoErogatore.OPT);
            var operatore = limitrofo(TipoErogatore.ESTERNO_PAGATO_BANCO);
            var centro = distanza();
            var ricerca = ricerca(List.of(opt, operatore, centro),
                contatto(opt, EsitoContatto.NON_DISPONIBILE), contatto(operatore, EsitoContatto.NON_DISPONIBILE));

            assertThat(ricerca.bloccoInterpelloADistanza()).isEmpty();
            assertThatNoException().isThrownBy(
                () -> presa.verificaInterpello(centro.accountId(), centro.ambito(), ricerca));
        }

        @Test
        @DisplayName("Un locale a cui il Banco ha ritirato il contatto non tiene bloccata la distanza")
        void localeRitiratoNonBlocca() {
            var ritirato = locale(TipoErogatore.OPT);
            var centro = distanza();
            var ricerca = ricerca(List.of(ritirato, centro), contatto(ritirato, EsitoContatto.RITIRATO));

            assertThat(ricerca.bloccoInterpelloADistanza()).isEmpty();
        }

        @Test
        @DisplayName("Stesso operatore del Centro locale e a distanza: la distanza aspetta il suo diniego locale")
        void stessoCentroLocaleEDistanza() {
            UUID centroId = UUID.randomUUID();
            var comeLocale = new ErogatoreCandidato(centroId, "Centro PICUS", TipoErogatore.INTERNO_BANCO, "napoli",
                AmbitoContatto.STESSO_COMUNE);
            var aDistanza = new ErogatoreCandidato(centroId, "Centro PICUS", TipoErogatore.INTERNO_BANCO, "napoli",
                AmbitoContatto.CENTRO_PICUS_A_DISTANZA);

            var primaDelDiniego = ricerca(List.of(comeLocale, aDistanza));
            var dopoIlDiniego = ricerca(List.of(comeLocale, aDistanza),
                contatto(comeLocale, EsitoContatto.NON_DISPONIBILE));

            assertThat(primaDelDiniego.bloccoInterpelloADistanza()).contains(BloccoRicerca.LOCALI_DA_VALUTARE);
            assertThat(dopoIlDiniego.bloccoInterpelloADistanza()).isEmpty();
            assertThat(dopoIlDiniego.ultimoPer(centroId, AmbitoContatto.CENTRO_PICUS_A_DISTANZA))
                .as("il diniego locale non vale per l'opzione a distanza").isEmpty();
        }
    }

    @Nested
    @DisplayName("Punto 4: molti candidati")
    class MoltiCandidati {

        @Test
        @DisplayName("Con 150 opzioni ogni esito resta legato alla propria opzione e il blocco si calcola su tutte")
        void esitiPerOpzioneSuMoltiCandidati() {
            List<ErogatoreCandidato> opzioni = new ArrayList<>();
            List<ContattoDisponibilita> storico = new ArrayList<>();
            for (int i = 0; i < 150; i++) {
                var opzione = i % 2 == 0 ? locale(TipoErogatore.OPT) : limitrofo(TipoErogatore.OPT);
                opzioni.add(opzione);
                storico.add(contatto(opzione, EsitoContatto.NON_DISPONIBILE));
            }
            var ultimo = opzioni.get(149);
            var centro = distanza();
            opzioni.add(centro);

            var tuttiNo = ricerca(opzioni, storico.toArray(ContattoDisponibilita[]::new));
            storico.set(149, contatto(ultimo, EsitoContatto.DISPONIBILE));
            var unoSi = ricerca(opzioni, storico.toArray(ContattoDisponibilita[]::new));

            assertThat(tuttiNo.compatibili()).hasSize(151);
            assertThat(tuttiNo.bloccoInterpelloADistanza()).isEmpty();
            assertThat(unoSi.bloccoInterpelloADistanza()).contains(BloccoRicerca.LOCALI_DA_VALUTARE);
            assertThat(unoSi.ultimoPer(ultimo.accountId(), ultimo.ambito()))
                .hasValueSatisfying(c -> assertThat(c.esito()).isEqualTo(EsitoContatto.DISPONIBILE));
            assertThat(unoSi.ultimoPer(opzioni.get(0).accountId(), opzioni.get(0).ambito()))
                .hasValueSatisfying(c -> assertThat(c.esito()).isEqualTo(EsitoContatto.NON_DISPONIBILE));
        }
    }

    private static ErogatoreCandidato locale(TipoErogatore tipo) {
        return new ErogatoreCandidato(UUID.randomUUID(), "Locale " + tipo, tipo, "napoli",
            AmbitoContatto.STESSO_COMUNE);
    }

    private static ErogatoreCandidato limitrofo(TipoErogatore tipo) {
        return new ErogatoreCandidato(UUID.randomUUID(), "Limitrofo " + tipo, tipo, "portici",
            AmbitoContatto.COMUNE_LIMITROFO);
    }

    private static ErogatoreCandidato distanza() {
        return new ErogatoreCandidato(UUID.randomUUID(), "Centro PICUS", TipoErogatore.INTERNO_BANCO, "napoli",
            AmbitoContatto.CENTRO_PICUS_A_DISTANZA);
    }

    private ContattoDisponibilita contatto(ErogatoreCandidato opzione, EsitoContatto esito) {
        return new ContattoDisponibilita(UUID.randomUUID(), presa.id(), opzione.accountId(), opzione.ambito(), esito,
            INVIO);
    }

    private static RicercaPratica ricerca(List<ErogatoreCandidato> compatibili, ContattoDisponibilita... storico) {
        return RicercaPratica.di(List.of(storico), () -> compatibili);
    }

    private static RichiestaDiMisura richiesta(StatoRichiesta stato) {
        return new RichiestaDiMisura(UUID.randomUUID(), UUID.randomUUID(), 1L, TipoDestinatario.PERSONA, "napoli",
            "Descrizione sintetica", INVIO, stato, null, null, null, null);
    }
}
