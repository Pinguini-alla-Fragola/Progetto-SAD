package it.unina.picus.richieste.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import it.unina.picus.catalogo.api.CatalogoApi.AmbitoErogazione;
import it.unina.picus.catalogo.api.CatalogoApi.ErogatoreCompatibile;
import it.unina.picus.catalogo.api.CatalogoApi.DatiMisura;
import it.unina.picus.catalogo.api.CatalogoApi.Misura;
import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.catalogo.api.RicercaErogatoriApi;
import it.unina.picus.comunicazioni.api.AvvisiOperativiApi;
import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.PraticaCambiataException;
import it.unina.picus.richieste.api.VersioneVista;
import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.RichiesteApi.AccordoInPresenza;
import it.unina.picus.richieste.api.RichiesteApi.AmbitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.DettagliAccordo;
import it.unina.picus.richieste.api.RichiesteApi.EsitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;
import it.unina.picus.richieste.api.RisorsaRichiesteNonTrovataException;
import it.unina.picus.richieste.interno.dominio.CaricoErogatore;
import it.unina.picus.richieste.interno.dominio.ContattiRepository;
import it.unina.picus.richieste.interno.dominio.RichiestaDiMisura;
import it.unina.picus.richieste.interno.dominio.ProposteRepository;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.shared.AccessoNegatoException;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;

/**
 * Regole del Service Layer di coordinamento con porte simulate: autorizzazione del solo Banco,
 * contatto unico con avviso al solo destinatario e assegnazione soltanto dopo una risposta
 * positiva ancora valida. L'atomicità reale è verificata su PostgreSQL nei test di integrazione.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("Servizio di coordinamento delle richieste")
@Tag("unit")
class ServizioCoordinamentoRichiesteTest {

    private static final long MISURA = 1L;
    private static final String COMUNE = "napoli";
    private static final String NOME_MISURA = "Accoglienza e ascolto";
    private static final Instant ORA = Instant.parse("2026-11-17T10:00:00Z");

    @Mock
    private RichiestaRepository richieste;
    @Mock
    private ContattiRepository contatti;
    @Mock
    private ProposteRepository proposte;
    @Mock
    private RicercaErogatoriApi catalogo;
    @Mock
    private ConsultazioneCatalogoApi misure;
    @Mock
    private AvvisiOperativiApi avvisi;
    @Mock
    private UtenzeApi utenze;

    private final IdentitaAutenticata banco = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);
    private final UUID richiestaId = UUID.randomUUID();
    private final UUID titolare = UUID.randomUUID();
    private final UUID locale = UUID.randomUUID();
    private final UUID centro = UUID.randomUUID();
    private ServizioCoordinamentoRichieste servizio;

    @BeforeEach
    void crea() {
        servizio = new ServizioCoordinamentoRichieste(richieste, contatti, proposte, catalogo, misure, avvisi,
                mock(SegnaliRichieste.class), utenze,
                Clock.fixed(ORA, ZoneOffset.UTC));
    }

    static Stream<IdentitaAutenticata> identitaNonBanco() {
        return Stream.of(
                null,
                new IdentitaAutenticata(null, RuoloUtente.BANCO),
                new IdentitaAutenticata(UUID.randomUUID(), null),
                new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.OPT),
                new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.OPERATORE));
    }

    @ParameterizedTest
    @MethodSource("identitaNonBanco")
    @DisplayName("OPT, operatori e identità incomplete non eseguono alcuna azione di coordinamento")
    void azioniRiservateAlBanco(IdentitaAutenticata attore) {
        UUID contatto = UUID.randomUUID();

        assertThatThrownBy(() -> servizio.prendiInCarico(attore, richiestaId)).isInstanceOf(AccessoNegatoException.class);
        assertThatThrownBy(() -> servizio.cercaErogatoriOrdinati(attore, richiestaId))
                .isInstanceOf(AccessoNegatoException.class);
        assertThatThrownBy(() -> servizio.interpellaErogatore(attore, richiestaId, locale, AmbitoContatto.STESSO_COMUNE))
                .isInstanceOf(AccessoNegatoException.class);
        assertThatThrownBy(() -> servizio.assegnaErogatore(attore, contatto)).isInstanceOf(AccessoNegatoException.class);
        assertThatThrownBy(() -> servizio.consultaContattoBanco(attore, richiestaId, contatto))
                .isInstanceOf(AccessoNegatoException.class);

        verifyNoInteractions(richieste, contatti, catalogo, misure, avvisi, utenze);
    }

    @Nested
    @DisplayName("Presa in carico e ricerca")
    class PresaInCaricoERicerca {

        @Test
        @DisplayName("La presa in carico salva Presa in carico sotto lock")
        void presaInCarico() {
            when(richieste.cercaPerAggiornamento(richiestaId)).thenReturn(Optional.of(richiesta(StatoRichiesta.CREATA)));
            when(misure.cercaMisura(MISURA)).thenReturn(Optional.of(misura()));
            when(richieste.aggiorna(eq(StatoRichiesta.CREATA), any(), any())).thenReturn(true);

            var sintesi = servizio.prendiInCarico(banco, richiestaId);

            var salvata = ArgumentCaptor.forClass(RichiestaDiMisura.class);
            verify(richieste).aggiorna(eq(StatoRichiesta.CREATA), salvata.capture(), any());
            assertThat(salvata.getValue().stato()).isEqualTo(StatoRichiesta.PRESA_IN_CARICO);
            assertThat(sintesi.stato()).isEqualTo(StatoRichiesta.PRESA_IN_CARICO);
        }

        @Test
        @DisplayName("Una presa in carico ripetuta è in conflitto e non salva nulla")
        void presaInCaricoRipetuta() {
            when(richieste.cercaPerAggiornamento(richiestaId))
                    .thenReturn(Optional.of(richiesta(StatoRichiesta.PRESA_IN_CARICO)));

            assertThatThrownBy(() -> servizio.prendiInCarico(banco, richiestaId))
                    .isInstanceOf(ConflittoRichiestaException.class);
            verify(richieste, never()).aggiorna(any(), any(), any());
        }

        @Test
        @DisplayName("Una richiesta inesistente non può essere presa in carico")
        void presaInCaricoInesistente() {
            when(richieste.cercaPerAggiornamento(richiestaId)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> servizio.prendiInCarico(banco, richiestaId))
                    .isInstanceOf(RisorsaRichiesteNonTrovataException.class);
        }

        @Test
        @DisplayName("La ricerca ordina con il carico calcolato all'istante corrente e non cambia lo stato")
        void ricercaSenzaTransizioni() {
            var opt = opzione(UUID.randomUUID(), TipoErogatore.OPT, AmbitoContatto.STESSO_COMUNE);
            var operatore = opzione(locale, TipoErogatore.INTERNO_BANCO, AmbitoContatto.STESSO_COMUNE);
            when(richieste.cercaPerId(richiestaId)).thenReturn(Optional.of(richiesta(StatoRichiesta.PRESA_IN_CARICO)));
            when(catalogo.cercaErogatoriCompatibili(MISURA, COMUNE)).thenReturn(List.of(opt, operatore));
            when(richieste.carichi(ORA)).thenReturn(Map.of(locale, new CaricoErogatore(4, 2, ORA)));

            var candidati = servizio.cercaErogatoriOrdinati(banco, richiestaId);

            assertThat(candidati).extracting(c -> c.erogatore().accountId()).containsExactly(locale, opt.accountId());
            assertThat(candidati.getFirst().caricoAppuntamenti()).isEqualTo(4);
            assertThat(candidati.getFirst().praticheDaFissare()).isEqualTo(2);
            assertThat(candidati.getFirst().ricalcoloTraMs()).isOne();
            verify(richieste, never()).cercaPerAggiornamento(any());
            verify(richieste, never()).aggiorna(any(), any(), any());
            verify(contatti).storico(richiestaId);
            verifyNoMoreInteractions(contatti);
            verifyNoInteractions(avvisi);
        }

        @Test
        @DisplayName("La OPT titolare non compare tra i candidati della propria richiesta")
        void titolareEsclusaDaiCandidati() {
            var propria = opzione(titolare, TipoErogatore.OPT, AmbitoContatto.STESSO_COMUNE);
            var operatore = opzione(locale, TipoErogatore.INTERNO_BANCO, AmbitoContatto.STESSO_COMUNE);
            when(richieste.cercaPerId(richiestaId)).thenReturn(Optional.of(richiesta(StatoRichiesta.PRESA_IN_CARICO)));
            when(catalogo.cercaErogatoriCompatibili(MISURA, COMUNE)).thenReturn(List.of(propria, operatore));
            when(richieste.carichi(ORA)).thenReturn(Map.of());

            var candidati = servizio.cercaErogatoriOrdinati(banco, richiestaId);

            assertThat(candidati).extracting(c -> c.erogatore().accountId()).containsExactly(locale);
        }

        @Test
        @DisplayName("Su una richiesta Creata gli erogatori compatibili si consultano senza cambiare lo stato")
        void ricercaSuRichiestaCreata() {
            var operatore = opzione(locale, TipoErogatore.INTERNO_BANCO, AmbitoContatto.STESSO_COMUNE);
            when(richieste.cercaPerId(richiestaId)).thenReturn(Optional.of(richiesta(StatoRichiesta.CREATA)));
            when(catalogo.cercaErogatoriCompatibili(MISURA, COMUNE)).thenReturn(List.of(operatore));
            when(richieste.carichi(ORA)).thenReturn(Map.of());

            var candidati = servizio.cercaErogatoriOrdinati(banco, richiestaId);

            assertThat(candidati).extracting(c -> c.erogatore().accountId()).containsExactly(locale);
            verify(richieste, never()).cercaPerAggiornamento(any());
            verify(richieste, never()).aggiorna(any(), any(), any());
            verifyNoInteractions(avvisi);
        }

        @Test
        @DisplayName("Con la richiesta già assegnata la ricerca è chiusa")
        void ricercaSuRichiestaAssegnata() {
            when(richieste.cercaPerId(richiestaId))
                    .thenReturn(Optional.of(richiesta(StatoRichiesta.IN_PROGRAMMAZIONE)));

            assertThatThrownBy(() -> servizio.cercaErogatoriOrdinati(banco, richiestaId))
                    .isInstanceOf(ConflittoRichiestaException.class);
            verifyNoInteractions(catalogo);
        }
    }

    @Nested
    @DisplayName("Interpello di un erogatore")
    class Interpello {

        @Test
        @DisplayName("Registra un contatto e un avviso per il solo destinatario scelto")
        void contattoEAvvisoUnici() {
            var altro = opzione(UUID.randomUUID(), TipoErogatore.OPT, AmbitoContatto.STESSO_COMUNE);
            preparaInterpello(List.of(opzione(locale, TipoErogatore.OPT, AmbitoContatto.STESSO_COMUNE), altro));
            var creato = contatto(locale, AmbitoContatto.STESSO_COMUNE, EsitoContatto.IN_ATTESA);
            when(contatti.registra(richiestaId, locale, AmbitoContatto.STESSO_COMUNE, NOME_MISURA, ORA))
                    .thenReturn(creato);

            var risultato = servizio.interpellaErogatore(banco, richiestaId, locale, AmbitoContatto.STESSO_COMUNE);

            assertThat(risultato).isEqualTo(creato);
            verify(avvisi).avvisaDisponibilita(richiestaId, creato.id(), locale);
            verifyNoMoreInteractions(avvisi);
            verify(richieste, never()).aggiorna(any(), any(), any());
        }

        @Test
        @DisplayName("La compatibilità dell'opzione scelta si ricontrolla sotto lock prima di registrare il contatto")
        void compatibilitaRicontrollataPrimaDelContatto() {
            preparaInterpello(List.of(opzione(locale, TipoErogatore.INTERNO_BANCO, AmbitoContatto.COMUNE_LIMITROFO)));
            var creato = contatto(locale, AmbitoContatto.COMUNE_LIMITROFO, EsitoContatto.IN_ATTESA);
            when(contatti.registra(richiestaId, locale, AmbitoContatto.COMUNE_LIMITROFO, NOME_MISURA, ORA))
                    .thenReturn(creato);

            servizio.interpellaErogatore(banco, richiestaId, locale, AmbitoContatto.COMUNE_LIMITROFO);

            var ordine = inOrder(catalogo, contatti, avvisi);
            ordine.verify(catalogo).cercaErogatoriCompatibili(MISURA, COMUNE);
            ordine.verify(catalogo).bloccaCompatibilita(MISURA, COMUNE, locale, AmbitoErogazione.COMUNE_LIMITROFO);
            ordine.verify(contatti).registra(richiestaId, locale, AmbitoContatto.COMUNE_LIMITROFO, NOME_MISURA, ORA);
            ordine.verify(avvisi).avvisaDisponibilita(richiestaId, creato.id(), locale);
        }

        @Test
        @DisplayName("Un erogatore che sotto lock non è più compatibile non riceve il contatto né l'avviso")
        void compatibilitaPersaPrimaDelContatto() {
            when(richieste.cercaPerAggiornamento(richiestaId))
                    .thenReturn(Optional.of(richiesta(StatoRichiesta.PRESA_IN_CARICO)));
            when(catalogo.cercaErogatoriCompatibili(MISURA, COMUNE))
                    .thenReturn(List.of(opzione(locale, TipoErogatore.INTERNO_BANCO, AmbitoContatto.STESSO_COMUNE)));
            when(catalogo.bloccaCompatibilita(MISURA, COMUNE, locale, AmbitoErogazione.STESSO_COMUNE)).thenReturn(false);

            assertThatThrownBy(() -> servizio.interpellaErogatore(banco, richiestaId, locale,
                    AmbitoContatto.STESSO_COMUNE)).isInstanceOf(ConflittoRichiestaException.class)
                    .hasMessage("L'erogatore non è più abilitato per questa opzione");
            verify(contatti, never()).registra(any(), any(), any(), any(), any());
            verifyNoInteractions(avvisi);
        }

        @Test
        @DisplayName("Con un contatto già in attesa il nuovo interpello è in conflitto senza scritture")
        void contattoGiaInAttesa() {
            when(richieste.cercaPerAggiornamento(richiestaId))
                    .thenReturn(Optional.of(richiesta(StatoRichiesta.PRESA_IN_CARICO)));
            when(contatti.storico(richiestaId)).thenReturn(List.of(
                    contatto(UUID.randomUUID(), AmbitoContatto.STESSO_COMUNE, EsitoContatto.IN_ATTESA)));

            assertThatThrownBy(() -> servizio.interpellaErogatore(banco, richiestaId, locale,
                    AmbitoContatto.STESSO_COMUNE)).isInstanceOf(ConflittoRichiestaException.class)
                    .hasMessage("Un contatto è ancora in attesa di risposta");
            verify(contatti, never()).registra(any(), any(), any(), any(), any());
            verifyNoInteractions(avvisi);
        }

        @Test
        @DisplayName("Un account o un ambito non restituiti dalla ricerca sono dati non validi")
        void opzioneNonCompatibile() {
            when(richieste.cercaPerAggiornamento(richiestaId))
                    .thenReturn(Optional.of(richiesta(StatoRichiesta.PRESA_IN_CARICO)));
            when(catalogo.cercaErogatoriCompatibili(MISURA, COMUNE))
                    .thenReturn(List.of(opzione(locale, TipoErogatore.OPT, AmbitoContatto.STESSO_COMUNE)));

            assertThatThrownBy(() -> servizio.interpellaErogatore(banco, richiestaId, locale,
                    AmbitoContatto.COMUNE_LIMITROFO)).isInstanceOf(DatiRichiestaNonValidiException.class);
            assertThatThrownBy(() -> servizio.interpellaErogatore(banco, richiestaId, UUID.randomUUID(),
                    AmbitoContatto.STESSO_COMUNE)).isInstanceOf(DatiRichiestaNonValidiException.class);
            verify(contatti, never()).registra(any(), any(), any(), any(), any());
            verifyNoInteractions(avvisi);
        }

        @Test
        @DisplayName("Erogatore e ambito sono obbligatori e vengono controllati prima di leggere la pratica")
        void datiObbligatori() {
            assertThatThrownBy(() -> servizio.interpellaErogatore(banco, richiestaId, null,
                    AmbitoContatto.STESSO_COMUNE)).isInstanceOf(DatiRichiestaNonValidiException.class);
            assertThatThrownBy(() -> servizio.interpellaErogatore(banco, richiestaId, locale, null))
                    .isInstanceOf(DatiRichiestaNonValidiException.class);
            verifyNoInteractions(richieste, contatti, avvisi);
        }

        @ParameterizedTest(name = "in {0}")
        @EnumSource(value = StatoRichiesta.class, names = "PRESA_IN_CARICO", mode = EnumSource.Mode.EXCLUDE)
        @DisplayName("Fuori da Presa in carico l'interpello è in conflitto")
        void statoIncompatibile(StatoRichiesta stato) {
            when(richieste.cercaPerAggiornamento(richiestaId)).thenReturn(Optional.of(richiesta(stato)));

            assertThatThrownBy(() -> servizio.interpellaErogatore(banco, richiestaId, locale,
                    AmbitoContatto.STESSO_COMUNE)).isInstanceOf(ConflittoRichiestaException.class);
            verifyNoInteractions(contatti, avvisi);
        }

        @Test
        @DisplayName("Una richiesta inesistente non può essere interpellata")
        void richiestaInesistente() {
            when(richieste.cercaPerAggiornamento(richiestaId)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> servizio.interpellaErogatore(banco, richiestaId, locale,
                    AmbitoContatto.STESSO_COMUNE)).isInstanceOf(RisorsaRichiesteNonTrovataException.class);
        }

        @Test
        @DisplayName("Il Centro PICUS a distanza attende il diniego delle opzioni locali")
        void remotoDopoLocali() {
            when(richieste.cercaPerAggiornamento(richiestaId))
                    .thenReturn(Optional.of(richiesta(StatoRichiesta.PRESA_IN_CARICO)));
            when(catalogo.cercaErogatoriCompatibili(MISURA, COMUNE)).thenReturn(List.of(
                    opzione(locale, TipoErogatore.OPT, AmbitoContatto.STESSO_COMUNE),
                    opzione(centro, TipoErogatore.INTERNO_BANCO, AmbitoContatto.CENTRO_PICUS_A_DISTANZA)));
            when(contatti.storico(richiestaId)).thenReturn(List.of());

            assertThatThrownBy(() -> servizio.interpellaErogatore(banco, richiestaId, centro,
                    AmbitoContatto.CENTRO_PICUS_A_DISTANZA)).isInstanceOf(ConflittoRichiestaException.class);
            verifyNoInteractions(avvisi);
        }

        @Test
        @DisplayName("Dopo il diniego dell'ultima opzione locale il Centro PICUS può essere interpellato")
        void remotoConLocaliDeclinati() {
            preparaInterpello(List.of(
                    opzione(locale, TipoErogatore.OPT, AmbitoContatto.STESSO_COMUNE),
                    opzione(centro, TipoErogatore.INTERNO_BANCO, AmbitoContatto.CENTRO_PICUS_A_DISTANZA)));
            when(contatti.storico(richiestaId)).thenReturn(List.of(
                    contatto(locale, AmbitoContatto.STESSO_COMUNE, EsitoContatto.NON_DISPONIBILE)));
            var creato = contatto(centro, AmbitoContatto.CENTRO_PICUS_A_DISTANZA, EsitoContatto.IN_ATTESA);
            when(contatti.registra(richiestaId, centro, AmbitoContatto.CENTRO_PICUS_A_DISTANZA, NOME_MISURA, ORA))
                    .thenReturn(creato);

            servizio.interpellaErogatore(banco, richiestaId, centro, AmbitoContatto.CENTRO_PICUS_A_DISTANZA);

            verify(avvisi).avvisaDisponibilita(richiestaId, creato.id(), centro);
        }

        @Test
        @DisplayName("Senza opzioni locali il Centro PICUS è subito utilizzabile")
        void remotoSenzaLocali() {
            preparaInterpello(List.of(
                    opzione(centro, TipoErogatore.INTERNO_BANCO, AmbitoContatto.CENTRO_PICUS_A_DISTANZA)));
            var creato = contatto(centro, AmbitoContatto.CENTRO_PICUS_A_DISTANZA, EsitoContatto.IN_ATTESA);
            when(contatti.registra(richiestaId, centro, AmbitoContatto.CENTRO_PICUS_A_DISTANZA, NOME_MISURA, ORA))
                    .thenReturn(creato);

            servizio.interpellaErogatore(banco, richiestaId, centro, AmbitoContatto.CENTRO_PICUS_A_DISTANZA);

            verify(avvisi).avvisaDisponibilita(richiestaId, creato.id(), centro);
        }

        private void preparaInterpello(List<ErogatoreCompatibile> opzioni) {
            when(richieste.cercaPerAggiornamento(richiestaId))
                    .thenReturn(Optional.of(richiesta(StatoRichiesta.PRESA_IN_CARICO)));
            when(catalogo.cercaErogatoriCompatibili(MISURA, COMUNE)).thenReturn(opzioni);
            when(catalogo.bloccaCompatibilita(eq(MISURA), eq(COMUNE), any(), any())).thenReturn(true);
            when(misure.cercaMisura(MISURA)).thenReturn(Optional.of(misura()));
        }
    }

    @Nested
    @DisplayName("Assegnazione")
    class Assegnazione {

        @ParameterizedTest(name = "contatto {0}")
        @EnumSource(value = EsitoContatto.class, names = "DISPONIBILE", mode = EnumSource.Mode.EXCLUDE)
        @DisplayName("Senza una risposta positiva non si assegna")
        void senzaDisponibilita(EsitoContatto esito) {
            var contatto = contatto(locale, AmbitoContatto.STESSO_COMUNE, esito);
            preparaContatto(contatto);

            assertThatThrownBy(() -> servizio.assegnaErogatore(banco, contatto.id()))
                    .isInstanceOf(ConflittoRichiestaException.class);
            verify(richieste, never()).aggiorna(any(), any(), any());
        }

        @Test
        @DisplayName("Una risposta positiva superata da un contatto successivo della stessa opzione non vale")
        void rispostaSuperata() {
            var positivo = contatto(locale, AmbitoContatto.STESSO_COMUNE, EsitoContatto.DISPONIBILE);
            var successivo = contatto(locale, AmbitoContatto.STESSO_COMUNE, EsitoContatto.NON_DISPONIBILE);
            preparaContatto(positivo);
            when(contatti.storico(richiestaId)).thenReturn(List.of(positivo, successivo));

            assertThatThrownBy(() -> servizio.assegnaErogatore(banco, positivo.id()))
                    .isInstanceOf(ConflittoRichiestaException.class);
            verify(richieste, never()).aggiorna(any(), any(), any());
        }

        @Test
        @DisplayName("Con un altro contatto in attesa non si assegna")
        void altroContattoInAttesa() {
            var positivo = contatto(locale, AmbitoContatto.STESSO_COMUNE, EsitoContatto.DISPONIBILE);
            preparaContatto(positivo);
            when(contatti.storico(richiestaId)).thenReturn(List.of(positivo,
                    contatto(UUID.randomUUID(), AmbitoContatto.STESSO_COMUNE, EsitoContatto.IN_ATTESA)));

            assertThatThrownBy(() -> servizio.assegnaErogatore(banco, positivo.id()))
                    .isInstanceOf(ConflittoRichiestaException.class);
            verifyNoInteractions(catalogo);
            verify(richieste, never()).aggiorna(any(), any(), any());
        }

        @Test
        @DisplayName("Una disponibilità della OPT titolare non porta all'assegnazione")
        void titolareNonAssegnata() {
            var positivo = contatto(titolare, AmbitoContatto.STESSO_COMUNE, EsitoContatto.DISPONIBILE);
            preparaContatto(positivo);
            when(contatti.storico(richiestaId)).thenReturn(List.of(positivo));

            assertThatThrownBy(() -> servizio.assegnaErogatore(banco, positivo.id()))
                    .isInstanceOf(ConflittoRichiestaException.class);
            verifyNoInteractions(catalogo);
            verify(richieste, never()).aggiorna(any(), any(), any());
        }

        @Test
        @DisplayName("Un erogatore non più abilitato non viene assegnato")
        void erogatoreNonPiuAbilitato() {
            var positivo = contatto(locale, AmbitoContatto.STESSO_COMUNE, EsitoContatto.DISPONIBILE);
            preparaContatto(positivo);
            when(contatti.storico(richiestaId)).thenReturn(List.of(positivo));
            when(catalogo.bloccaCompatibilita(MISURA, COMUNE, locale, AmbitoErogazione.STESSO_COMUNE)).thenReturn(false);

            assertThatThrownBy(() -> servizio.assegnaErogatore(banco, positivo.id()))
                    .isInstanceOf(ConflittoRichiestaException.class);
            verify(richieste, never()).aggiorna(any(), any(), any());
        }

        @Test
        @DisplayName("Assegnatario, ambito e In programmazione sono salvati con un unico aggiornamento")
        void assegnazioneRegistrataInsieme() {
            var positivo = contatto(locale, AmbitoContatto.COMUNE_LIMITROFO, EsitoContatto.DISPONIBILE);
            preparaContatto(positivo);
            when(contatti.storico(richiestaId)).thenReturn(List.of(positivo));
            when(catalogo.bloccaCompatibilita(MISURA, COMUNE, locale, AmbitoErogazione.COMUNE_LIMITROFO)).thenReturn(true);
            when(misure.cercaMisura(MISURA)).thenReturn(Optional.of(misura()));
            when(richieste.aggiorna(eq(StatoRichiesta.PRESA_IN_CARICO), any(), any())).thenReturn(true);

            var sintesi = servizio.assegnaErogatore(banco, positivo.id());

            var salvata = ArgumentCaptor.forClass(RichiestaDiMisura.class);
            verify(richieste).aggiorna(eq(StatoRichiesta.PRESA_IN_CARICO), salvata.capture(), any());
            assertThat(salvata.getValue().stato()).isEqualTo(StatoRichiesta.IN_PROGRAMMAZIONE);
            assertThat(salvata.getValue().erogatoreId()).isEqualTo(locale);
            assertThat(salvata.getValue().erogatoreAmbito()).isEqualTo(AmbitoContatto.COMUNE_LIMITROFO);
            assertThat(sintesi.stato()).isEqualTo(StatoRichiesta.IN_PROGRAMMAZIONE);
        }

        @Test
        @DisplayName("Un contatto inesistente non può essere usato per assegnare")
        void contattoInesistente() {
            UUID contatto = UUID.randomUUID();
            when(contatti.cercaRiferimento(contatto)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> servizio.assegnaErogatore(banco, contatto))
                    .isInstanceOf(RisorsaRichiesteNonTrovataException.class);
            verify(richieste, never()).cercaPerAggiornamento(any());
            verify(catalogo, never()).bloccaCompatibilita(anyLong(), any(), any(), any());
        }

        private void preparaContatto(ContattoDisponibilita contatto) {
            when(contatti.cercaRiferimento(contatto.id()))
                    .thenReturn(Optional.of(new ContattiRepository.Riferimento(richiestaId, contatto.erogatoreId())));
            when(richieste.cercaPerAggiornamento(richiestaId))
                    .thenReturn(Optional.of(richiesta(StatoRichiesta.PRESA_IN_CARICO)));
            when(contatti.cerca(contatto.id())).thenReturn(Optional.of(contatto));
        }
    }

    @Nested
    @DisplayName("Conferma dell'accordo")
    class Conferma {

        private final DettagliAccordo accordo = new AccordoInPresenza(Instant.parse("2026-12-01T09:30:00Z"),
                "Sede sintetica, Napoli", "Nome", "Referente", "0810000000");

        @Test
        @DisplayName("Ricontrolla solo la revoca dell'erogatore, non le regole di una nuova assegnazione")
        void soloRevocaRicontrollata() {
            when(richieste.cercaPerAggiornamento(richiestaId)).thenReturn(Optional.of(inProgrammazione()));
            when(utenze.bloccaAccountAttivo(locale)).thenReturn(true);
            when(richieste.aggiorna(eq(StatoRichiesta.IN_PROGRAMMAZIONE), any(), any())).thenReturn(true);
            when(misure.cercaMisura(MISURA)).thenReturn(Optional.of(misura()));

            var dettaglio = servizio.confermaAccordo(banco, richiestaId, accordo);

            assertThat(dettaglio.richiesta().stato()).isEqualTo(StatoRichiesta.CONFERMATA);
            verify(catalogo, never()).bloccaCompatibilita(anyLong(), any(), any(), any());
        }

        @Test
        @DisplayName("Un erogatore revocato dopo l'assegnazione impedisce la conferma")
        void erogatoreRevocato() {
            when(richieste.cercaPerAggiornamento(richiestaId)).thenReturn(Optional.of(inProgrammazione()));
            when(utenze.bloccaAccountAttivo(locale)).thenReturn(false);

            assertThatThrownBy(() -> servizio.confermaAccordo(banco, richiestaId, accordo))
                    .isInstanceOf(ConflittoRichiestaException.class);
            verify(richieste, never()).aggiorna(any(), any(), any());
        }

        @Test
        @DisplayName("Un appuntamento già passato all'ora della conferma è rifiutato sulla data, senza aggiornare la pratica")
        void appuntamentoPassato() {
            when(richieste.cercaPerAggiornamento(richiestaId)).thenReturn(Optional.of(inProgrammazione()));
            var passato = new AccordoInPresenza(ORA.minusSeconds(60), "Sede sintetica, Napoli", "Nome", "Referente",
                    "0810000000");

            assertThatThrownBy(() -> servizio.confermaAccordo(banco, richiestaId, passato))
                    .isInstanceOfSatisfying(DatiRichiestaNonValidiException.class, errore -> assertThat(errore.campi())
                            .containsEntry("dataOra", "Indica una data e un orario non ancora passati"));
            verify(richieste, never()).aggiorna(any(), any(), any());
        }

        @Test
        @DisplayName("Un appuntamento fissato proprio all'ora della conferma è ancora valido")
        void appuntamentoAllOraDellaConferma() {
            when(richieste.cercaPerAggiornamento(richiestaId)).thenReturn(Optional.of(inProgrammazione()));
            when(utenze.bloccaAccountAttivo(locale)).thenReturn(true);
            when(richieste.aggiorna(eq(StatoRichiesta.IN_PROGRAMMAZIONE), any(), any())).thenReturn(true);
            when(misure.cercaMisura(MISURA)).thenReturn(Optional.of(misura()));
            var adesso = new AccordoInPresenza(ORA, "Sede sintetica, Napoli", "Nome", "Referente", "0810000000");

            assertThat(servizio.confermaAccordo(banco, richiestaId, adesso).richiesta().stato())
                    .isEqualTo(StatoRichiesta.CONFERMATA);
        }

        @Test
        @DisplayName("Con uno stato visto superato la conferma è in conflitto e non scrive nulla")
        void statoVistoSuperato() {
            when(richieste.cercaPerAggiornamento(richiestaId)).thenReturn(Optional.of(inProgrammazione()));

            assertThatThrownBy(() -> servizio.confermaAccordo(banco, richiestaId, accordo,
                    VersioneVista.stato(StatoRichiesta.PRESA_IN_CARICO)))
                    .isInstanceOf(PraticaCambiataException.class);
            verify(richieste, never()).aggiorna(any(), any(), any());
            verifyNoInteractions(avvisi);
        }

        @Test
        @DisplayName("Una precondizione che non ammette nessuno stato blocca la conferma")
        void nessunoStatoAmmesso() {
            when(richieste.cercaPerAggiornamento(richiestaId)).thenReturn(Optional.of(inProgrammazione()));

            assertThatThrownBy(() -> servizio.confermaAccordo(banco, richiestaId, accordo,
                    VersioneVista.stati(Set.of())))
                    .isInstanceOf(PraticaCambiataException.class);
            verify(richieste, never()).aggiorna(any(), any(), any());
            verifyNoInteractions(avvisi);
        }

        @Test
        @DisplayName("Una proposta arrivata dopo la lettura blocca la conferma con i dati di prima")
        void revisioneSuperata() {
            when(richieste.cercaPerAggiornamento(richiestaId)).thenReturn(Optional.of(inProgrammazione()));
            when(proposte.elenco(richiestaId)).thenReturn(List.of());

            assertThatThrownBy(() -> servizio.confermaAccordo(banco, richiestaId, accordo,
                    new VersioneVista(Set.of(StatoRichiesta.IN_PROGRAMMAZIONE), 1)))
                    .isInstanceOf(PraticaCambiataException.class);
            verify(richieste, never()).aggiorna(any(), any(), any());
        }

        @Test
        @DisplayName("Con stato e revisione ancora attuali la conferma passa")
        void versioneAttuale() {
            when(richieste.cercaPerAggiornamento(richiestaId)).thenReturn(Optional.of(inProgrammazione()));
            when(proposte.elenco(richiestaId)).thenReturn(List.of());
            when(utenze.bloccaAccountAttivo(locale)).thenReturn(true);
            when(richieste.aggiorna(eq(StatoRichiesta.IN_PROGRAMMAZIONE), any(), any())).thenReturn(true);
            when(misure.cercaMisura(MISURA)).thenReturn(Optional.of(misura()));

            var dettaglio = servizio.confermaAccordo(banco, richiestaId, accordo,
                    new VersioneVista(Set.of(StatoRichiesta.IN_PROGRAMMAZIONE), 0));

            assertThat(dettaglio.richiesta().stato()).isEqualTo(StatoRichiesta.CONFERMATA);
        }

        @Test
        @DisplayName("Il rifiuto pensato durante la ricerca non chiude una trattativa")
        void rifiutoSuStatoSuperato() {
            when(richieste.cercaPerAggiornamento(richiestaId)).thenReturn(Optional.of(inProgrammazione()));

            assertThatThrownBy(() -> servizio.rifiutaRichiesta(banco, richiestaId,
                    VersioneVista.stato(StatoRichiesta.PRESA_IN_CARICO)))
                    .isInstanceOf(PraticaCambiataException.class);
            verify(richieste, never()).aggiorna(any(), any(), any());
            verifyNoInteractions(contatti, avvisi);
        }

        private RichiestaDiMisura inProgrammazione() {
            return new RichiestaDiMisura(richiestaId, titolare, MISURA, TipoDestinatario.PERSONA, COMUNE,
                    null, Instant.parse("2026-11-01T09:00:00Z"), StatoRichiesta.IN_PROGRAMMAZIONE, locale, null, null,
                    AmbitoContatto.STESSO_COMUNE);
        }
    }

    private RichiestaDiMisura richiesta(StatoRichiesta stato) {
        return new RichiestaDiMisura(richiestaId, titolare, MISURA, TipoDestinatario.PERSONA, COMUNE,
                null, Instant.parse("2026-11-01T09:00:00Z"), stato, null, null, null, null);
    }

    private static Misura misura() {
        return new Misura(MISURA, new DatiMisura("M01", NOME_MISURA, "Descrizione", false), true);
    }

    private ContattoDisponibilita contatto(UUID erogatore, AmbitoContatto ambito, EsitoContatto esito) {
        return new ContattoDisponibilita(UUID.randomUUID(), richiestaId, erogatore, ambito, esito,
                Instant.parse("2026-11-02T09:00:00Z"));
    }

    private static ErogatoreCompatibile opzione(UUID account, TipoErogatore tipo, AmbitoContatto ambito) {
        return new ErogatoreCompatibile(account, "Erogatore " + account, tipo, COMUNE,
                AmbitoErogazione.valueOf(ambito.name()));
    }
}
