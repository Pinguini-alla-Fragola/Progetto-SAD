package it.unina.picus.monitoraggio.interno.applicazione;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.math.BigInteger;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

import it.unina.picus.monitoraggio.api.DatiConteggiNonValidiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.ConteggioOpt;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.VoceMisura;
import it.unina.picus.monitoraggio.api.ConteggiOptApi.CategoriaVoce;
import it.unina.picus.monitoraggio.interno.applicazione.ConsultazioneConteggiOpt.ConteggioEsatto;
import it.unina.picus.monitoraggio.interno.applicazione.ConsultazioneConteggiOpt.TotaleEsatto;
import it.unina.picus.monitoraggio.interno.dominio.ConfigurazioneTrimestre;
import it.unina.picus.monitoraggio.interno.dominio.StatoVersioneCategorie;
import it.unina.picus.monitoraggio.interno.dominio.TracciatoMonitoraggio;
import it.unina.picus.monitoraggio.interno.dominio.VersioneCategorie;
import it.unina.picus.monitoraggio.interno.dominio.VoceCategoriaVersione;
import it.unina.picus.monitoraggio.interno.persistenza.ConfigurazioneMonitoraggioJpa;
import it.unina.picus.monitoraggio.interno.persistenza.ConfigurazioneMonitoraggioRepository;
import it.unina.picus.monitoraggio.interno.persistenza.ConteggioOptJpa;
import it.unina.picus.monitoraggio.interno.persistenza.ConteggioOptRepository;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.utenze.api.UtenzeApi.AccountSintetico;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;

@ExtendWith(MockitoExtension.class)
@DisplayName("Task #174 · Salvataggio e isolamento dei conteggi OPT")
@Tag("unit")
class MonitoraggioOptServiceTest {

    @Mock private ConteggioOptRepository conteggiRepo;
    @Mock private ConfigurazioneMonitoraggioRepository configRepo;
    @Mock private ConsultazioneCatalogoApi catalogo;
    @Mock private UtenzeApi utenze;

    private MonitoraggioOptService service;
    private final Instant now = Instant.parse("2026-05-10T10:00:00Z");
    private final List<TracciatoMonitoraggio> tracciatiLetti = new ArrayList<>();
    private List<String> codiciProvvisori = List.of();

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);
        lenient().when(configRepo.bloccaPerRegistrazione())
                .thenReturn(Optional.of(new ConfigurazioneMonitoraggioJpa((short) 1, false, null)));
        service = new MonitoraggioOptService(
                conteggiRepo, configRepo,
                trimestre -> new ConfigurazioneTrimestre.NonConfigurata(trimestre, true),
                this::versioneProvvisoria,
                catalogo, utenze, fixedClock);
    }

    @Test
    @DisplayName("Salva i conteggi validi associandoli alla OPT titolare, periodo e misura")
    void salvataggioConteggiValidi() {
        UUID optId = UUID.randomUUID();
        IdentitaAutenticata opt = mockIdentita(optId, RuoloUtente.OPT);
        Trimestre q1 = new Trimestre(2026, 1);

        attivaCategorie("PERSONE_RAGGIUNTE", "MINORI");
        when(catalogo.cercaMisura(10L)).thenReturn(Optional.of(mock()));
        when(conteggiRepo.inserisciSeAssente(any(UUID.class), eq(optId), eq(2026), eq(1), eq(10L),
                anyString(), anyLong(), eq(now))).thenReturn(1);

        service.registraConteggiOpt(opt, q1, List.of(
                new VoceMisura(10L, "PERSONE_RAGGIUNTE", 42L),
                new VoceMisura(10L, "MINORI", 15L)));

        var ordine = inOrder(conteggiRepo);
        ordine.verify(conteggiRepo).inserisciSeAssente(
                any(UUID.class), eq(optId), eq(2026), eq(1), eq(10L), eq("MINORI"), eq(15L), eq(now));
        ordine.verify(conteggiRepo).inserisciSeAssente(
                any(UUID.class), eq(optId), eq(2026), eq(1), eq(10L), eq("PERSONE_RAGGIUNTE"), eq(42L), eq(now));
        ordine.verifyNoMoreInteractions();
    }

    @Test
    @DisplayName("Una correzione ammessa aggiorna la riga già bloccata senza un salvataggio esplicito")
    void correzioneSenzaSave() {
        UUID optId = UUID.randomUUID();
        IdentitaAutenticata opt = mockIdentita(optId, RuoloUtente.OPT);
        attivaCategorie("MINORI");
        when(catalogo.cercaMisura(10L)).thenReturn(Optional.of(mock()));
        when(configRepo.bloccaPerRegistrazione())
                .thenReturn(Optional.of(new ConfigurazioneMonitoraggioJpa((short) 1, true, null)));
        ConteggioOptJpa esistente = new ConteggioOptJpa(
                UUID.randomUUID(), optId, 2026, 1, 10L, "MINORI", 15L, now.minusSeconds(60));
        when(conteggiRepo.findByOptIdAndAnnoAndTrimestreAndMisuraIdAndVoce(optId, 2026, 1, 10L, "MINORI"))
                .thenReturn(Optional.of(esistente));

        service.registraConteggiOpt(opt, new Trimestre(2026, 1), List.of(new VoceMisura(10L, "MINORI", 18L)));

        assertEquals(18L, esistente.getValore());
        assertEquals(now, esistente.getAggiornatoIl());
        verify(conteggiRepo, never()).save(any());
    }

    @Test
    @DisplayName("La ritrasmissione identica dello stesso invio è idempotente")
    void ritrasmissioneIdenticaIdempotente() {
        UUID optId = UUID.randomUUID();
        IdentitaAutenticata opt = mockIdentita(optId, RuoloUtente.OPT);
        Trimestre q1 = new Trimestre(2026, 1);

        attivaCategorie("MINORI");
        when(catalogo.cercaMisura(10L)).thenReturn(Optional.of(mock()));

        ConteggioOptJpa esistente = new ConteggioOptJpa(
                UUID.randomUUID(), optId, 2026, 1, 10L, "MINORI", 15L, now.minusSeconds(60));
        when(conteggiRepo.findByOptIdAndAnnoAndTrimestreAndMisuraIdAndVoce(optId, 2026, 1, 10L, "MINORI"))
                .thenReturn(Optional.of(esistente));

        service.registraConteggiOpt(opt, q1, List.of(new VoceMisura(10L, "MINORI", 15L)));

        verify(conteggiRepo).inserisciSeAssente(
                any(UUID.class), eq(optId), eq(2026), eq(1), eq(10L), eq("MINORI"), eq(15L), eq(now));
        verify(conteggiRepo, never()).save(any());
    }

    @Test
    @DisplayName("Dati non validi o negativi vengono rifiutati con dettaglio sui campi senza salvare")
    void validazioneDatiNonValidi() {
        IdentitaAutenticata opt = mockIdentita(UUID.randomUUID(), RuoloUtente.OPT);
        Trimestre q1 = new Trimestre(2026, 1);

        when(catalogo.cercaMisura(10L)).thenReturn(Optional.of(mock()));

        DatiConteggiNonValidiException ex = assertThrows(
                DatiConteggiNonValidiException.class,
                () -> service.registraConteggiOpt(opt, q1, List.of(new VoceMisura(10L, "VOCE_INESISTENTE", -5L))));

        assertTrue(ex.campi().containsKey("voci[0].voce"));
        assertTrue(ex.campi().containsKey("voci[0].valore"));
        verifyNoInteractions(conteggiRepo);
    }

    @Test
    @DisplayName("La consultazione su più trimestri aggrega il cumulativo per OPT, misura e voce")
    void consultazioneCumulativa() {
        UUID optId = UUID.randomUUID();
        IdentitaAutenticata opt = mockIdentita(optId, RuoloUtente.OPT);

        AccountSintetico accountOpt = mock(AccountSintetico.class);
        when(accountOpt.ruolo()).thenReturn(RuoloUtente.OPT);
        when(utenze.cercaAccount(optId)).thenReturn(Optional.of(accountOpt));

        ConteggioOptJpa r1 = new ConteggioOptJpa(UUID.randomUUID(), optId, 2026, 1, 10L, "PERSONE_RAGGIUNTE", 20L, now);
        ConteggioOptJpa r2 = new ConteggioOptJpa(UUID.randomUUID(), optId, 2026, 2, 10L, "PERSONE_RAGGIUNTE", 30L, now);
        when(conteggiRepo.cercaNelPeriodo(optId, 2026, 1, 2026, 2)).thenReturn(List.of(r1, r2));

        List<ConteggioOpt> risultato = service.consultaConteggiOpt(
                opt, optId, new Trimestre(2026, 1), new Trimestre(2026, 2));

        assertEquals(List.of(new ConteggioOpt(optId, new VoceMisura(10L, "PERSONE_RAGGIUNTE", 50L))), risultato);
    }

    @Test
    @DisplayName("Il riepilogo del Banco ricava righe e totali da un'unica lettura dei conteggi")
    void riepilogoDaUnaSolaLettura() {
        IdentitaAutenticata banco = mockIdentita(UUID.randomUUID(), RuoloUtente.BANCO);
        UUID optA = UUID.randomUUID();
        UUID optB = UUID.randomUUID();
        when(conteggiRepo.cercaNelPeriodo(null, 2026, 1, 2026, 2)).thenReturn(List.of(
                new ConteggioOptJpa(UUID.randomUUID(), optA, 2026, 1, 10L, "MINORI", Long.MAX_VALUE, now),
                new ConteggioOptJpa(UUID.randomUUID(), optA, 2026, 1, 10L, "ANZIANI", 0L, now),
                new ConteggioOptJpa(UUID.randomUUID(), optB, 2026, 2, 10L, "MINORI", 2L, now)));

        var riepilogo = service.consultaRiepilogoEsatto(banco, new Trimestre(2026, 1), new Trimestre(2026, 2));

        verify(conteggiRepo).cercaNelPeriodo(null, 2026, 1, 2026, 2);
        verifyNoMoreInteractions(conteggiRepo);
        assertEquals(List.of(
                new ConteggioEsatto(optA, 10L, "MINORI", BigInteger.valueOf(Long.MAX_VALUE)),
                new ConteggioEsatto(optA, 10L, "ANZIANI", BigInteger.ZERO),
                new ConteggioEsatto(optB, 10L, "MINORI", BigInteger.TWO)), riepilogo.righe());
        assertEquals(List.of(
                new TotaleEsatto(10L, "MINORI", BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.TWO)),
                new TotaleEsatto(10L, "ANZIANI", BigInteger.ZERO)), riepilogo.totali(),
                "lo zero dichiarato ha un totale, le voci mai dichiarate no");
    }

    @Test
    @DisplayName("Il riepilogo di tutte le OPT è riservato al Banco e un rifiuto non legge i conteggi")
    void riepilogoSoloBanco() {
        Trimestre q1 = new Trimestre(2026, 1);
        for (RuoloUtente ruolo : List.of(RuoloUtente.OPT, RuoloUtente.OPERATORE)) {
            IdentitaAutenticata attore = mockIdentita(UUID.randomUUID(), ruolo);
            assertThrows(SecurityException.class, () -> service.consultaRiepilogoEsatto(attore, q1, q1));
        }
        verifyNoInteractions(conteggiRepo);
    }

    @Test
    @DisplayName("Isolamento: una OPT estranea o un attore non OPT riceve SecurityException")
    void isolamentoTraAttori() {
        UUID optTitolare = UUID.randomUUID();
        IdentitaAutenticata altraOpt = mockIdentita(UUID.randomUUID(), RuoloUtente.OPT);
        IdentitaAutenticata banco = mockIdentita(UUID.randomUUID(), RuoloUtente.BANCO);
        Trimestre q1 = new Trimestre(2026, 1);

        assertThrows(SecurityException.class, () -> service.consultaConteggiOpt(altraOpt, optTitolare, q1, q1));
        assertThrows(SecurityException.class, () -> service.registraConteggiOpt(
                banco, q1, List.of(new VoceMisura(10L, "PERSONE_RAGGIUNTE", 10L))));
        verifyNoInteractions(conteggiRepo);
    }

    @Test
    @DisplayName("Prima di ogni pubblicazione le categorie sono le voci della versione v0.1 delle OPT, nel loro ordine")
    void categorieDelRegimeTransitorio() {
        attivaCategorie("MINORI", "ANZIANI");
        var attese = List.of(new CategoriaVoce("MINORI", "Descrizione MINORI"),
                new CategoriaVoce("ANZIANI", "Descrizione ANZIANI"));

        assertEquals(attese, service.elencoCategorieAttive());
        assertEquals(attese, service.elencoCategoriePerTrimestre(new Trimestre(2026, 1)));
        assertEquals(List.of(TracciatoMonitoraggio.TM_OPT_01, TracciatoMonitoraggio.TM_OPT_01), tracciatiLetti);
    }

    private void attivaCategorie(String... codici) {
        codiciProvvisori = List.of(codici);
    }

    private VersioneCategorie versioneProvvisoria(TracciatoMonitoraggio tracciato) {
        tracciatiLetti.add(tracciato);
        var voci = IntStream.range(0, codiciProvvisori.size())
                .mapToObj(i -> new VoceCategoriaVersione(codiciProvvisori.get(i),
                        "Descrizione " + codiciProvvisori.get(i), "Definizione sintetica", i))
                .toList();
        return new VersioneCategorie(UUID.randomUUID(), tracciato, "v0.1", StatoVersioneCategorie.LEGACY,
                "Tracciato sintetico v0.1", now, now, 0, voci);
    }

    private IdentitaAutenticata mockIdentita(UUID id, RuoloUtente ruolo) {
        IdentitaAutenticata identita = mock(IdentitaAutenticata.class);
        lenient().when(identita.accountId()).thenReturn(id);
        lenient().when(identita.ruolo()).thenReturn(ruolo);
        return identita;
    }
}
