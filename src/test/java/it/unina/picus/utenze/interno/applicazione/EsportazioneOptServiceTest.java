package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import it.unina.picus.shared.AccessoNegatoException;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RiferimentiCatalogo;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.dominio.ArchivioAnagraficaOpt;
import it.unina.picus.utenze.interno.dominio.ArchivioAnagraficaOpt.AnagraficaCsv;

/** #669 · Andata e ritorno tra esportazione e lettore con lo stesso tracciato del modello. */
@Tag("unit")
@Tag("task-672")
class EsportazioneOptServiceTest {

    private static final IdentitaAutenticata BANCO = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);
    private final ArchivioAnagraficaOpt archivio = mock(ArchivioAnagraficaOpt.class);
    private final RiferimentiCatalogo catalogo = mock(RiferimentiCatalogo.class);
    private final EsportazioneOptService servizio = new EsportazioneOptService(archivio, catalogo);

    @ParameterizedTest
    @EnumSource(value = RuoloUtente.class, names = { "OPT", "OPERATORE" })
    void accessoNegatoPrimaDellaLettura(RuoloUtente ruolo) {
        var attore = new IdentitaAutenticata(UUID.randomUUID(), ruolo);
        assertThatThrownBy(() -> servizio.esporta(attore)).isInstanceOf(AccessoNegatoException.class);
        verifyNoInteractions(archivio, catalogo);
    }

    @ParameterizedTest
    @ValueSource(strings = { "=", "+", "-", "@", "＝", "＋", "－", "＠" })
    void protezioneReversibile(String prefisso) throws Exception {
        String nome = prefisso + "Città; \"Amici\"";
        var opt = new AnagraficaCsv(prefisso + "123", nome, "napoli", "+sede@picus.test");
        when(archivio.anagraficheEsportabili()).thenReturn(List.of(opt));
        when(catalogo.codiciIstatComuni(List.of("napoli"))).thenReturn(Map.of("napoli", "063049"));
        byte[] file = servizio.esporta(BANCO);
        assertThat(new String(file, StandardCharsets.UTF_8))
                .contains("'\t" + prefisso + "123", "'\t" + prefisso + "Città", "'\t+sede@picus.test");
        var righe = LettoreCsvOpt.leggi(new ByteArrayInputStream(file));
        assertThat(righe).hasSize(1);
        assertThat(righe.getFirst().errori()).isEmpty();
        var dati = RegistrazioneOptService.DatiOpt.valida(righe.getFirst().dati());
        assertThat(dati.nome()).isEqualTo(nome);
        assertThat(dati.codiceStruttura()).isEqualTo(opt.codiceStruttura());
        assertThat(dati.email()).isEqualTo(opt.email());
        assertThat(dati.comuneCodice()).isEqualTo("063049");
    }

    @Test
    void apostrofoLetteraleEDuplicati() {
        String csv = "codice_struttura;nome_opt;comune;email\n"
                + "'\t+1;'=Nome;063049;uno@picus.test\n"
                + "+1;Due;063049;due@picus.test\n";
        var righe = LettoreCsvOpt.leggi(new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)));
        assertThat(righe.getFirst().dati().nome()).isEqualTo("'=Nome");
        assertThat(righe).allSatisfy(r -> assertThat(r.errori()).contains("Codice struttura ripetuto nel file."));
    }

    @Test
    void nessunFileParzialeSeMancaIlCodiceIstat() {
        when(archivio.anagraficheEsportabili()).thenReturn(List.of(
                new AnagraficaCsv("A", "Ente", "assente", "ente@picus.test")));
        assertThatThrownBy(() -> servizio.esporta(BANCO)).isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining("ente@picus.test");
    }
}
