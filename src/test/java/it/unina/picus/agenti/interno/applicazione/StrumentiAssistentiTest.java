package it.unina.picus.agenti.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import it.unina.picus.agenti.interno.dominio.Ambito;
import it.unina.picus.registro.api.AnnotazioniApi;
import it.unina.picus.shared.AccessoNegatoException;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

@DisplayName("Assistenti AI: strumenti per ruolo, permessi e voci del registro")
@Tag("unit")
@Tag("task-607")
class StrumentiAssistentiTest {

    private final ConfermaAzioni conferme = org.mockito.Mockito.mock(ConfermaAzioni.class);

    private static final Clock OROLOGIO = Clock.fixed(Instant.parse("2026-12-13T09:00:00Z"), ZoneOffset.UTC);

    private final List<String> voci = new ArrayList<>();
    private final AnnotazioniApi registro = (istante, operazione, stato, account, ruolo, ip, risorsa) ->
            voci.add(operazione + " " + stato + " " + ruolo + " " + risorsa + " " + ip);

    @Test
    @DisplayName("Ogni ruolo vede solo i suoi strumenti, in ordine di nome")
    void perRuolo() {
        StrumentiAssistenti strumenti = new StrumentiAssistenti(List.of(
                strumento("richieste_opt", Ambito.LETTURA, Set.of(RuoloUtente.OPT), (c, a) -> Map.of()),
                strumento("chi_sono", Ambito.LETTURA, EnumSet.allOf(RuoloUtente.class), (c, a) -> Map.of()),
                strumento("prepara_comunicazione", Ambito.AZIONI, Set.of(RuoloUtente.BANCO), (c, a) -> Map.of())),
                registro, OROLOGIO, conferme);

        assertThat(strumenti.per(RuoloUtente.OPT)).extracting(StrumentoAssistente::nome)
                .containsExactly("chi_sono", "richieste_opt");
        assertThat(strumenti.trova(RuoloUtente.BANCO, "richieste_opt")).isEmpty();
        assertThat(strumenti.trova(RuoloUtente.BANCO, null)).isEmpty();
        assertThat(strumenti.ambitoDi("prepara_comunicazione")).contains(Ambito.AZIONI);
        assertThat(strumenti.ambitoDi("non_esiste")).isEmpty();
    }

    @Test
    @DisplayName("Nomi non validi o ripetuti fermano l'avvio")
    void nomiControllati() {
        assertThatThrownBy(() -> new StrumentiAssistenti(List.of(strumento("Chi-Sono", Ambito.LETTURA,
                Set.of(RuoloUtente.OPT), (c, a) -> Map.of())), registro, OROLOGIO, conferme))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new StrumentiAssistenti(List.of(
                strumento("chi_sono", Ambito.LETTURA, Set.of(RuoloUtente.OPT), (c, a) -> Map.of()),
                strumento("chi_sono", Ambito.LETTURA, Set.of(RuoloUtente.BANCO), (c, a) -> Map.of())),
                registro, OROLOGIO, conferme)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("Un'esecuzione riuscita restituisce i dati e annota strumento ed esito, mai gli argomenti")
    void riuscita() {
        StrumentiAssistenti strumenti = new StrumentiAssistenti(List.of(strumento("conta", Ambito.LETTURA,
                Set.of(RuoloUtente.OPT), (c, a) -> Map.of("valore", a.intero("quanti", 1, 10, 3)))),
                registro, OROLOGIO, conferme);

        EsitoStrumento esito = strumenti.esegui(chiamata(RuoloUtente.OPT, Ambito.LETTURA), "conta",
                Map.of("quanti", 7));

        assertThat(esito.errata()).isFalse();
        assertThat(esito.dati()).isEqualTo(Map.of("valore", 7));
        assertThat(voci).containsExactly("ASSISTENTE_STRUMENTO 200 OPT conta 203.0.113.7");
    }

    @Test
    @DisplayName("Strumento di un altro ruolo, permesso mancante, argomenti sbagliati: errori per il modello")
    void errori() {
        StrumentiAssistenti strumenti = new StrumentiAssistenti(List.of(
                strumento("conta", Ambito.LETTURA, Set.of(RuoloUtente.OPT),
                        (c, a) -> Map.of("valore", a.intero("quanti", 1, 10, 3))),
                strumento("prepara", Ambito.AZIONI, Set.of(RuoloUtente.OPT), (c, a) -> Map.of())),
                registro, OROLOGIO, conferme);
        ChiamataAssistente opt = chiamata(RuoloUtente.OPT, Ambito.LETTURA);

        assertThat(strumenti.esegui(chiamata(RuoloUtente.BANCO, Ambito.LETTURA), "conta", Map.of()).errore())
                .contains("non disponibile");
        assertThat(strumenti.esegui(opt, "prepara", Map.of()).errore()).contains("permesso");
        assertThat(strumenti.esegui(opt, "conta", Map.of("quanti", 11)).errore()).contains("tra 1 e 10");
        assertThat(strumenti.esegui(opt, "conta", Map.of("quanto", 1)).errore())
                .isEqualTo("Argomento non previsto: quanto.");

        assertThat(voci).containsExactly("ASSISTENTE_STRUMENTO 404 BANCO null 203.0.113.7",
                "ASSISTENTE_STRUMENTO 403 OPT prepara 203.0.113.7", "ASSISTENTE_STRUMENTO 400 OPT conta 203.0.113.7",
                "ASSISTENTE_STRUMENTO 400 OPT conta 203.0.113.7");
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    @DisplayName("Un errore inatteso torna come messaggio generico, senza dettagli interni")
    void erroreInatteso(CapturedOutput log) {
        StrumentiAssistenti strumenti = new StrumentiAssistenti(List.of(strumento("rotto", Ambito.LETTURA,
                Set.of(RuoloUtente.OPT), (c, a) -> {
                    throw new IllegalStateException("tabella mancante: utenze_account");
                })), registro, OROLOGIO, conferme);

        EsitoStrumento esito = strumenti.esegui(chiamata(RuoloUtente.OPT, Ambito.LETTURA), "rotto", null);

        assertThat(log.getAll()).contains("ERROR", "IllegalStateException", "StrumentiAssistentiTest.java")
                .doesNotContain("utenze_account");
        assertThat(esito.errore()).doesNotContain("utenze_account").contains("Riprova");
        assertThat(voci).containsExactly("ASSISTENTE_STRUMENTO 500 OPT rotto 203.0.113.7");
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    @DisplayName("Una lettura inattesa lascia solo tipo, origine e contesto tecnico nel log")
    void origineErrore(CapturedOutput log) {
        var rotto = strumento("inatteso", Ambito.LETTURA, Set.of(RuoloUtente.OPT),
                (c, a) -> java.util.Optional.empty().get());
        var strumenti = new StrumentiAssistenti(List.of(rotto), registro, OROLOGIO, conferme);
        strumenti.esegui(chiamata(RuoloUtente.OPT, Ambito.LETTURA), "inatteso", Map.of());
        assertThat(log.getAll()).contains("inatteso", "NoSuchElementException", "StrumentiAssistentiTest.java")
                .doesNotContain("Optional.get", "No value present");
    }

    @Test
    @DisplayName("Accesso negato, dato assente e valori rifiutati dai moduli tornano come frasi fisse, senza il "
            + "messaggio dell'eccezione")
    void rifiutiDeiModuli() {
        StrumentiAssistenti strumenti = new StrumentiAssistenti(List.of(
                strumento("negato", Ambito.LETTURA, Set.of(RuoloUtente.OPT), (c, a) -> {
                    throw new AccessoNegatoException("richiesta 4f1c di Mario Rossi");
                }),
                strumento("assente", Ambito.LETTURA, Set.of(RuoloUtente.OPT), (c, a) -> {
                    throw new NoSuchElementException("richiesta 4f1c di Mario Rossi");
                }),
                strumento("rifiutato", Ambito.LETTURA, Set.of(RuoloUtente.OPT), (c, a) -> {
                    throw new IllegalArgumentException("richiesta 4f1c di Mario Rossi");
                })), registro, OROLOGIO, conferme);
        ChiamataAssistente opt = chiamata(RuoloUtente.OPT, Ambito.LETTURA);

        List<String> errori = List.of(strumenti.esegui(opt, "negato", Map.of()).errore(),
                strumenti.esegui(opt, "assente", Map.of()).errore(),
                strumenti.esegui(opt, "rifiutato", Map.of()).errore());

        assertThat(errori).allSatisfy(errore -> assertThat(errore).isNotBlank().doesNotContain("Mario"));
        assertThat(errori.get(0)).contains("non è consultabile");
        assertThat(errori.get(1)).contains("Non c'è niente");
        assertThat(errori.get(2)).contains("controlla gli argomenti");
        assertThat(voci).containsExactly("ASSISTENTE_STRUMENTO 403 OPT negato 203.0.113.7",
                "ASSISTENTE_STRUMENTO 404 OPT assente 203.0.113.7",
                "ASSISTENTE_STRUMENTO 400 OPT rifiutato 203.0.113.7");
    }

    private static ChiamataAssistente chiamata(RuoloUtente ruolo, Ambito... ambiti) {
        return new ChiamataAssistente(new IdentitaAutenticata(UUID.randomUUID(), ruolo), "c1",
                "https://assistente.example/client.json", Set.of(ambiti), "203.0.113.7");
    }

    private static StrumentoAssistente strumento(String nome, Ambito ambito, Set<RuoloUtente> ruoli,
            BiFunction<ChiamataAssistente, ArgomentiStrumento, Object> corpo) {
        return new StrumentoAssistente() {
            @Override
            public String nome() {
                return nome;
            }

            @Override
            public String titolo() {
                return nome;
            }

            @Override
            public String descrizione() {
                return "Strumento di prova";
            }

            @Override
            public Map<String, Object> schemaArgomenti() {
                return SchemaArgomenti.oggetto().intero("quanti", "Quanti", 1, 10).mappa();
            }

            @Override
            public Ambito ambito() {
                return ambito;
            }

            @Override
            public Set<RuoloUtente> ruoli() {
                return ruoli;
            }

            @Override
            public Object esegui(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
                return corpo.apply(chiamata, argomenti);
            }
        };
    }
}
