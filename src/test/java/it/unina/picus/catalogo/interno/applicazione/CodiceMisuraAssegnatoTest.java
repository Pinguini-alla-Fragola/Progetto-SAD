package it.unina.picus.catalogo.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.catalogo.api.CatalogoApi.DatiMisura;
import it.unina.picus.catalogo.interno.dominio.CodiceMisura;
import it.unina.picus.catalogo.interno.dominio.CodiceMisuraDuplicatoException;
import it.unina.picus.catalogo.interno.dominio.DatiMisuraNonValidiException;
import it.unina.picus.catalogo.interno.dominio.MisuraDiCatalogo;
import it.unina.picus.catalogo.interno.dominio.MisuraRepository;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/** Codice di una misura creata senza indicarlo: la serie M01, M02… e le creazioni concorrenti. */
@Tag("unit")
@DisplayName("Codice assegnato a una nuova misura")
class CodiceMisuraAssegnatoTest {

    private static final IdentitaAutenticata BANCO = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);
    private static final DatiMisura SENZA_CODICE = new DatiMisura(null, "Nome", "Descrizione", true);

    private final MisuraRepository archivio = mock(MisuraRepository.class);
    private final List<MisuraDiCatalogo> salvate = new ArrayList<>();
    private ServizioGestioneCatalogo servizio;

    @BeforeEach
    void prepara() {
        servizio = new ServizioGestioneCatalogo(archivio, new SegnaliCatalogo(mock(SegnalazioniApi.class)));
        when(archivio.trovaTutte()).thenAnswer(chiamata -> List.copyOf(salvate));
        when(archivio.salvaNuova(any())).thenAnswer(chiamata -> Optional.of(salva(chiamata.getArgument(0))));
    }

    static Stream<Arguments> serie() {
        return Stream.of(
                Arguments.of(List.of(), "M01"),
                Arguments.of(List.of("M01", "m12", "M03", "EXTRA", "M99-B"), "M13"),
                Arguments.of(List.of("M99"), "M100"),
                Arguments.of(List.of("M999999998"), "M999999999"),
                Arguments.of(List.of("M01", "M999999999"), "M02"),
                Arguments.of(List.of("m01", "M02", "M999999999"), "M03"),
                Arguments.of(List.of("M999999999"), "M01"));
    }

    @ParameterizedTest(name = "dopo {0} viene {1}")
    @MethodSource("serie")
    @DisplayName("Il codice segue il più alto della serie, ignora gli altri formati e resta entro 10 caratteri (#488)")
    void successivo(List<String> usati, String atteso) {
        assertThat(CodiceMisura.successivo(usati)).isEqualTo(atteso).hasSizeLessThanOrEqualTo(10);
    }

    @Test
    @DisplayName("Se un'altra creazione prende il codice nel frattempo si passa al successivo, senza conflitto")
    void codicePresoNelFrattempo() {
        doAnswer(chiamata -> {
            salva(chiamata.getArgument(0));
            return Optional.empty();
        }).doAnswer(chiamata -> Optional.of(salva(chiamata.getArgument(0)))).when(archivio).salvaNuova(any());

        assertThat(servizio.creaMisura(BANCO, SENZA_CODICE).dati())
                .isEqualTo(new DatiMisura("M02", "Nome", "Descrizione", true));
    }

    @Test
    @DisplayName("Conflitti ripetuti finiscono in un errore dopo i tentativi previsti")
    void conflittiRipetuti() {
        doReturn(Optional.empty()).when(archivio).salvaNuova(any());

        assertThatThrownBy(() -> servizio.creaMisura(BANCO, SENZA_CODICE))
                .isInstanceOf(CodiceMisuraDuplicatoException.class);
        verify(archivio, times(ServizioGestioneCatalogo.TENTATIVI_CODICE)).salvaNuova(any());
    }

    @Test
    @DisplayName("Un codice indicato resta quello, e un conflitto arriva subito a chi lo ha scelto")
    void codiceIndicato() {
        DatiMisura indicato = new DatiMisura("T01", "Nome", "Descrizione", false);
        assertThat(servizio.creaMisura(BANCO, indicato).dati()).isEqualTo(indicato);
        verify(archivio, never()).trovaTutte();

        doReturn(Optional.empty()).when(archivio).salvaNuova(any());
        assertThatThrownBy(() -> servizio.creaMisura(BANCO, indicato))
                .isInstanceOf(CodiceMisuraDuplicatoException.class);
        verify(archivio, times(2)).salvaNuova(any());
    }

    @Test
    @DisplayName("Un codice vuoto non è un codice mancante, e senza codice gli altri campi restano obbligatori")
    void datiNonValidi() {
        assertThatThrownBy(() -> servizio.creaMisura(BANCO, new DatiMisura(" ", "Nome", "Descrizione", false)))
                .isInstanceOfSatisfying(DatiMisuraNonValidiException.class,
                        errore -> assertThat(errore.campi()).containsOnlyKeys("codice"));
        assertThatThrownBy(() -> servizio.creaMisura(BANCO, new DatiMisura(null, null, " ", false)))
                .isInstanceOfSatisfying(DatiMisuraNonValidiException.class,
                        errore -> assertThat(errore.campi()).containsOnlyKeys("nome", "descrizione"));
        verify(archivio, never()).salvaNuova(any());
    }

    private MisuraDiCatalogo salva(MisuraDiCatalogo nuova) {
        MisuraDiCatalogo salvata = MisuraDiCatalogo.ricostruita(salvate.size() + 1L, nuova.codice(), nuova.nome(),
                nuova.descrizione(), nuova.erogabileADistanza(), nuova.attiva());
        salvate.add(salvata);
        return salvata;
    }
}
