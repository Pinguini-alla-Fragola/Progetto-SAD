package it.unina.picus.richieste.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.richieste.api.RichiesteApi.AmbitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.ErogatoreCandidato;
import it.unina.picus.richieste.api.RichiesteApi.Candidato;
import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;

/**
 * Politica d'ordinamento dei candidati (#49, criterio 2 della #102): prossimità, poi operatori
 * del Banco prima delle OPT, poi minor carico; nome e UUID rendono soltanto stabile l'ordine.
 */
@DisplayName("Ordinamento degli erogatori compatibili")
@Tag("unit")
class OrdinamentoErogatoriTest {

    private static final Instant ORA = Instant.parse("2026-12-13T10:00:00Z");

    private static CaricoErogatore carico(int confermati) {
        return new CaricoErogatore(confermati, 0, ORA.plusSeconds(60));
    }

    @Test
    @DisplayName("La prossimità prevale su tipo e carico: stesso comune, limitrofo, Centro PICUS a distanza")
    void prossimitaPrevaleSuTipoECarico() {
        var remoto = opzione("Centro PICUS", TipoErogatore.INTERNO_BANCO, AmbitoContatto.CENTRO_PICUS_A_DISTANZA);
        var limitrofo = opzione("Operatore limitrofo", TipoErogatore.INTERNO_BANCO, AmbitoContatto.COMUNE_LIMITROFO);
        var locale = opzione("OPT locale", TipoErogatore.OPT, AmbitoContatto.STESSO_COMUNE);

        var ordinati = OrdinamentoErogatori.ordina(List.of(remoto, limitrofo, locale),
                Map.of(locale.accountId(), carico(9)), ORA);

        assertThat(nomi(ordinati)).containsExactly("OPT locale", "Operatore limitrofo", "Centro PICUS");
    }

    @Test
    @DisplayName("A pari prossimità gli operatori del Banco precedono le OPT anche con più carico; "
            + "tra loro decide il carico")
    void operatoriDelBancoPrimaDelleOpt() {
        var opt = opzione("OPT", TipoErogatore.OPT, AmbitoContatto.STESSO_COMUNE);
        var esterno = opzione("Esterno", TipoErogatore.ESTERNO_PAGATO_BANCO, AmbitoContatto.STESSO_COMUNE);
        var interno = opzione("Interno", TipoErogatore.INTERNO_BANCO, AmbitoContatto.STESSO_COMUNE);

        // L'esterno ha meno carico dell'interno e la OPT meno di entrambi: una precedenza fissa
        // dell'interno sull'esterno, o del carico sul ruolo, produrrebbe un ordine diverso.
        var ordinati = OrdinamentoErogatori.ordina(List.of(opt, interno, esterno),
                Map.of(esterno.accountId(), new CaricoErogatore(1, 2, ORA), interno.accountId(), carico(3)), ORA);

        assertThat(nomi(ordinati)).containsExactly("Esterno", "Interno", "OPT");
        assertThat(ordinati).extracting(Candidato::caricoAppuntamenti).containsExactly(1, 3, 0);
        assertThat(ordinati).extracting(Candidato::praticheDaFissare).containsExactly(2, 0, 0);
        assertThat(ordinati).extracting(Candidato::caricoMinore).containsExactly(true, false, false);
    }

    @Test
    @DisplayName("A pari prossimità e tipo viene prima il minor carico, riportato nel candidato")
    void minorCaricoPrima() {
        var pesante = opzione("A", TipoErogatore.OPT, AmbitoContatto.COMUNE_LIMITROFO);
        var libero = opzione("B", TipoErogatore.OPT, AmbitoContatto.COMUNE_LIMITROFO);
        var medio = opzione("C", TipoErogatore.OPT, AmbitoContatto.COMUNE_LIMITROFO);

        var ordinati = OrdinamentoErogatori.ordina(List.of(pesante, libero, medio),
                Map.of(pesante.accountId(), carico(4), medio.accountId(), carico(2)), ORA);

        assertThat(nomi(ordinati)).containsExactly("B", "C", "A");
        assertThat(ordinati).extracting(Candidato::caricoAppuntamenti).containsExactly(0, 2, 4);
    }

    @Test
    @DisplayName("Un erogatore senza appuntamenti confermati ha carico zero")
    void caricoAssenteValeZero() {
        var occupato = opzione("A", TipoErogatore.OPT, AmbitoContatto.STESSO_COMUNE);
        var senzaCarico = opzione("Z", TipoErogatore.OPT, AmbitoContatto.STESSO_COMUNE);

        var ordinati = OrdinamentoErogatori.ordina(List.of(occupato, senzaCarico),
                Map.of(occupato.accountId(), carico(1)), ORA);

        assertThat(ordinati).extracting(c -> c.erogatore().accountId())
                .containsExactly(senzaCarico.accountId(), occupato.accountId());
        assertThat(ordinati.getFirst().caricoAppuntamenti()).isZero();
        assertThat(ordinati.getFirst().caricoMinore()).isTrue();
    }

    @Test
    @DisplayName("A parità completa decidono il nome senza distinzione di maiuscole e poi l'UUID")
    void paritaRisolteInModoStabile() {
        // "Beta" precede "alfa" in un confronto che distingue le maiuscole: l'ordine atteso vale
        // solo se il nome è confrontato senza distinzione. Gli UUID fissi arrivano in ordine inverso.
        var beta = opzione("Beta", TipoErogatore.OPT, AmbitoContatto.STESSO_COMUNE);
        var alfa = opzione("alfa", TipoErogatore.OPT, AmbitoContatto.STESSO_COMUNE);
        var omonimoMinore = opzione(UUID.fromString("00000000-0000-0000-0000-000000000001"), "Omonimo",
                TipoErogatore.OPT, AmbitoContatto.STESSO_COMUNE);
        var omonimoMaggiore = opzione(UUID.fromString("00000000-0000-0000-0000-000000000002"), "Omonimo",
                TipoErogatore.OPT, AmbitoContatto.STESSO_COMUNE);

        var ordinati = OrdinamentoErogatori.ordina(List.of(omonimoMaggiore, beta, omonimoMinore, alfa), Map.of(), ORA);
        assertThat(ordinati).noneMatch(Candidato::caricoMinore);
        assertThat(ordinati).allMatch(c -> c.ricalcoloTraMs() == null);

        assertThat(ordinati).extracting(c -> c.erogatore().accountId()).containsExactly(
                alfa.accountId(), beta.accountId(), omonimoMinore.accountId(), omonimoMaggiore.accountId());
    }

    @Test
    @DisplayName("Lo stesso account compare una volta per ciascuna opzione compatibile")
    void stessoAccountInPiuOpzioni() {
        UUID centro = UUID.randomUUID();
        var locale = new ErogatoreCandidato(centro, "Centro", TipoErogatore.INTERNO_BANCO, "napoli",
                AmbitoContatto.STESSO_COMUNE);
        var remoto = new ErogatoreCandidato(centro, "Centro", TipoErogatore.INTERNO_BANCO, "napoli",
                AmbitoContatto.CENTRO_PICUS_A_DISTANZA);
        var opt = opzione("OPT", TipoErogatore.OPT, AmbitoContatto.COMUNE_LIMITROFO);

        var ordinati = OrdinamentoErogatori.ordina(List.of(remoto, opt, locale), Map.of(centro, carico(2)), ORA);

        assertThat(ordinati).extracting(c -> c.erogatore().ambito()).containsExactly(
                AmbitoContatto.STESSO_COMUNE, AmbitoContatto.COMUNE_LIMITROFO,
                AmbitoContatto.CENTRO_PICUS_A_DISTANZA);
        assertThat(ordinati).extracting(Candidato::caricoAppuntamenti)
                .as("il carico del centro vale per entrambe le sue opzioni")
                .containsExactly(2, 0, 2);
    }

    @Test
    @DisplayName("Senza opzioni compatibili il risultato è vuoto")
    void nessunaOpzione() {
        assertThat(OrdinamentoErogatori.ordina(List.of(), Map.of(UUID.randomUUID(), carico(3)), ORA)).isEmpty();
    }

    @Test
    @DisplayName("Due minimi a pari merito e un unico ricalcolo limitato ai candidati compatibili")
    void minimi() {
        var a = opzione("Alfa", TipoErogatore.INTERNO_BANCO, AmbitoContatto.STESSO_COMUNE);
        var b = opzione("Beta", TipoErogatore.ESTERNO_PAGATO_BANCO, AmbitoContatto.STESSO_COMUNE);
        var c = opzione("Gamma", TipoErogatore.INTERNO_BANCO, AmbitoContatto.STESSO_COMUNE);
        var ordinati = OrdinamentoErogatori.ordina(List.of(c, b, a), Map.of(
                a.accountId(), new CaricoErogatore(1, 2, ORA.plusSeconds(120)),
                b.accountId(), carico(1), c.accountId(), carico(3),
                UUID.randomUUID(), new CaricoErogatore(1, 0, ORA)), ORA);
        assertThat(nomi(ordinati)).containsExactly("Alfa", "Beta", "Gamma");
        assertThat(ordinati).extracting(Candidato::caricoMinore).containsExactly(true, true, false);
        assertThat(ordinati).extracting(Candidato::ricalcoloTraMs).containsOnly(60_001L);
    }

    private static ErogatoreCandidato opzione(String nome, TipoErogatore tipo, AmbitoContatto ambito) {
        return opzione(UUID.randomUUID(), nome, tipo, ambito);
    }

    private static ErogatoreCandidato opzione(UUID account, String nome, TipoErogatore tipo, AmbitoContatto ambito) {
        return new ErogatoreCandidato(account, nome, tipo, "napoli", ambito);
    }

    private static List<String> nomi(List<Candidato> candidati) {
        return candidati.stream().map(c -> c.erogatore().nomeVisualizzato()).toList();
    }
}
