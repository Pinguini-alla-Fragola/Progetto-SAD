package it.unina.picus.richieste.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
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
 *
 * Con la Q-10 (#662, collaudo #665) dentro il gruppo contano solo gli appuntamenti confermati: le pratiche da
 * fissare si mostrano ma non spostano l'ordine. "Carico minore" segna tutti i minimi del gruppo, a pari merito,
 * solo se nel gruppo c'è un carico più alto. I test in fondo alla classe completano questi casi: pratiche da
 * fissare che non contano, erogatori equivalenti con carichi diversi, minimi gruppo per gruppo, stabilità
 * rispetto all'ordine di ingresso e attesa del ricalcolo all'istante esatto dell'inizio.
 */
@DisplayName("Ordinamento degli erogatori compatibili")
@Tag("unit")
@Tag("task-665")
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

    @Test
    @DisplayName("Le pratiche da fissare non spostano l'ordine: a pari confermati decide il nome")
    void daFissareNonContanoNellOrdine() {
        var alfa = opzione("Alfa", TipoErogatore.INTERNO_BANCO, AmbitoContatto.STESSO_COMUNE);
        var beta = opzione("Beta", TipoErogatore.INTERNO_BANCO, AmbitoContatto.STESSO_COMUNE);
        var gamma = opzione("Gamma", TipoErogatore.INTERNO_BANCO, AmbitoContatto.STESSO_COMUNE);

        var ordinati = OrdinamentoErogatori.ordina(List.of(gamma, beta, alfa), Map.of(
            alfa.accountId(), carico(1, 5),
            beta.accountId(), carico(1, 0),
            gamma.accountId(), carico(0, 9)), ORA);

        assertThat(nomi(ordinati)).containsExactly("Gamma", "Alfa", "Beta");
        assertThat(ordinati).extracting(Candidato::praticheDaFissare).containsExactly(9, 5, 0);
        assertThat(ordinati).extracting(Candidato::caricoMinore).containsExactly(true, false, false);
    }

    @Test
    @DisplayName("Due erogatori equivalenti: precede il meno carico; OPT, limitrofi e remoto non li superano")
    void equivalentiConCarichiDiversi() {
        var interno = opzione("Operatore interno", TipoErogatore.INTERNO_BANCO, AmbitoContatto.STESSO_COMUNE);
        var esterno = opzione("Operatore esterno", TipoErogatore.ESTERNO_PAGATO_BANCO, AmbitoContatto.STESSO_COMUNE);
        var optLocale = opzione("OPT locale", TipoErogatore.OPT, AmbitoContatto.STESSO_COMUNE);
        var limitrofo = opzione("Operatore limitrofo", TipoErogatore.INTERNO_BANCO, AmbitoContatto.COMUNE_LIMITROFO);
        var optLimitrofa = opzione("OPT limitrofa", TipoErogatore.OPT, AmbitoContatto.COMUNE_LIMITROFO);
        var remoto = opzione("Centro PICUS", TipoErogatore.INTERNO_BANCO, AmbitoContatto.CENTRO_PICUS_A_DISTANZA);

        var ordinati = OrdinamentoErogatori.ordina(List.of(remoto, optLimitrofa, limitrofo, optLocale, interno, esterno),
            Map.of(interno.accountId(), carico(3, 0), esterno.accountId(), carico(1, 2)), ORA);

        assertThat(nomi(ordinati)).containsExactly("Operatore esterno", "Operatore interno", "OPT locale",
            "Operatore limitrofo", "OPT limitrofa", "Centro PICUS");
        assertThat(ordinati).extracting(Candidato::caricoAppuntamenti).containsExactly(1, 3, 0, 0, 0, 0);
        assertThat(ordinati).extracting(Candidato::caricoMinore)
            .as("il minimo si segna solo nel gruppo degli operatori del Banco nello stesso comune")
            .containsExactly(true, false, false, false, false, false);
    }

    @Test
    @DisplayName("Scambiando i carichi dei due equivalenti si scambia anche il loro ordine")
    void scambioDeiCarichi() {
        var interno = opzione("Operatore interno", TipoErogatore.INTERNO_BANCO, AmbitoContatto.STESSO_COMUNE);
        var esterno = opzione("Operatore esterno", TipoErogatore.ESTERNO_PAGATO_BANCO, AmbitoContatto.STESSO_COMUNE);

        var prima = OrdinamentoErogatori.ordina(List.of(interno, esterno),
            Map.of(interno.accountId(), carico(1, 0), esterno.accountId(), carico(3, 0)), ORA);
        var dopo = OrdinamentoErogatori.ordina(List.of(interno, esterno),
            Map.of(interno.accountId(), carico(3, 0), esterno.accountId(), carico(1, 0)), ORA);

        assertThat(nomi(prima)).containsExactly("Operatore interno", "Operatore esterno");
        assertThat(nomi(dopo)).containsExactly("Operatore esterno", "Operatore interno");
    }

    @Test
    @DisplayName("I minimi si calcolano gruppo per gruppo, anche a pari merito, e mai in un gruppo tutto uguale")
    void minimiPerGruppo() {
        var bancoLibero = opzione("Banco libero", TipoErogatore.INTERNO_BANCO, AmbitoContatto.STESSO_COMUNE);
        var bancoOccupato = opzione("Banco occupato", TipoErogatore.INTERNO_BANCO, AmbitoContatto.STESSO_COMUNE);
        var optA = opzione("OPT A", TipoErogatore.OPT, AmbitoContatto.STESSO_COMUNE);
        var optB = opzione("OPT B", TipoErogatore.OPT, AmbitoContatto.STESSO_COMUNE);
        var optC = opzione("OPT C", TipoErogatore.OPT, AmbitoContatto.STESSO_COMUNE);
        var remotoA = opzione("Remoto A", TipoErogatore.INTERNO_BANCO, AmbitoContatto.CENTRO_PICUS_A_DISTANZA);
        var remotoB = opzione("Remoto B", TipoErogatore.INTERNO_BANCO, AmbitoContatto.CENTRO_PICUS_A_DISTANZA);

        var ordinati = OrdinamentoErogatori.ordina(
            List.of(remotoB, optC, bancoOccupato, optA, remotoA, bancoLibero, optB),
            Map.of(bancoOccupato.accountId(), carico(2, 0), optA.accountId(), carico(1, 0),
                optB.accountId(), carico(1, 3), optC.accountId(), carico(4, 0),
                remotoA.accountId(), carico(1, 0), remotoB.accountId(), carico(1, 0)), ORA);

        assertThat(nomi(ordinati)).containsExactly("Banco libero", "Banco occupato", "OPT A", "OPT B", "OPT C",
            "Remoto A", "Remoto B");
        assertThat(ordinati).extracting(Candidato::caricoMinore)
            .containsExactly(true, false, true, true, false, false, false);
    }

    @Test
    @DisplayName("L'ordine non dipende dall'ordine in cui arrivano le opzioni, anche con omonimi e pari carico")
    void ordineStabile() {
        var omonimo1 = opzione(UUID.fromString("00000000-0000-0000-0000-00000000000a"), "Centro Ascolto",
            TipoErogatore.OPT, AmbitoContatto.STESSO_COMUNE);
        var omonimo2 = opzione(UUID.fromString("00000000-0000-0000-0000-00000000000b"), "centro ascolto",
            TipoErogatore.OPT, AmbitoContatto.STESSO_COMUNE);
        var alfa = opzione("alfa", TipoErogatore.OPT, AmbitoContatto.STESSO_COMUNE);
        var zeta = opzione("Zeta", TipoErogatore.OPT, AmbitoContatto.STESSO_COMUNE);
        var carichi = Map.of(zeta.accountId(), carico(0, 4), omonimo2.accountId(), carico(0, 1));
        var atteso = List.of(alfa.accountId(), omonimo1.accountId(), omonimo2.accountId(), zeta.accountId());

        for (List<ErogatoreCandidato> ingresso : permutazioni(List.of(omonimo1, omonimo2, alfa, zeta))) {
            var ordinati = OrdinamentoErogatori.ordina(ingresso, carichi, ORA);
            assertThat(ordinati).extracting(c -> c.erogatore().accountId()).as("ingresso %s", nomiIngresso(ingresso))
                .containsExactlyElementsOf(atteso);
        }
    }

    @Test
    @DisplayName("All'istante esatto dell'inizio il ricalcolo è tra 1 ms: l'appuntamento conta ancora")
    void ricalcoloAllIstanteEsatto() {
        var uno = opzione("Uno", TipoErogatore.INTERNO_BANCO, AmbitoContatto.STESSO_COMUNE);

        var ordinati = OrdinamentoErogatori.ordina(List.of(uno),
            Map.of(uno.accountId(), new CaricoErogatore(1, 0, ORA)), ORA);

        assertThat(ordinati.getFirst().caricoAppuntamenti()).isEqualTo(1);
        assertThat(ordinati.getFirst().ricalcoloTraMs()).isEqualTo(1L);
    }

    @Test
    @DisplayName("Il ricalcolo è unico per la lista: il primo inizio tra tutti i candidati, di qualunque gruppo")
    void ricalcoloUnico() {
        var locale = opzione("Locale", TipoErogatore.INTERNO_BANCO, AmbitoContatto.STESSO_COMUNE);
        var remoto = opzione("Remoto", TipoErogatore.INTERNO_BANCO, AmbitoContatto.CENTRO_PICUS_A_DISTANZA);
        var libero = opzione("Libero", TipoErogatore.OPT, AmbitoContatto.COMUNE_LIMITROFO);

        var ordinati = OrdinamentoErogatori.ordina(List.of(locale, remoto, libero), Map.of(
            locale.accountId(), new CaricoErogatore(2, 0, ORA.plus(Duration.ofDays(1))),
            remoto.accountId(), new CaricoErogatore(1, 0, ORA.plus(Duration.ofMinutes(30)))), ORA);

        assertThat(ordinati).extracting(Candidato::ricalcoloTraMs)
            .containsOnly(Duration.ofMinutes(30).toMillis() + 1);
    }

    @Test
    @DisplayName("Senza appuntamenti confermati non c'è ricalcolo, anche con pratiche da fissare")
    void senzaConfermatiNessunRicalcolo() {
        var uno = opzione("Uno", TipoErogatore.OPT, AmbitoContatto.STESSO_COMUNE);
        var due = opzione("Due", TipoErogatore.OPT, AmbitoContatto.STESSO_COMUNE);

        var ordinati = OrdinamentoErogatori.ordina(List.of(uno, due),
            Map.of(uno.accountId(), new CaricoErogatore(0, 2, null)), ORA);

        assertThat(ordinati).allSatisfy(candidato -> {
            assertThat(candidato.ricalcoloTraMs()).isNull();
            assertThat(candidato.caricoMinore()).isFalse();
        });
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

    private static CaricoErogatore carico(int confermati, int daFissare) {
        return new CaricoErogatore(confermati, daFissare, confermati == 0 ? null : ORA.plus(Duration.ofHours(2)));
    }

    private static List<String> nomiIngresso(List<ErogatoreCandidato> opzioni) {
        return opzioni.stream().map(ErogatoreCandidato::nomeVisualizzato).toList();
    }

    private static List<List<ErogatoreCandidato>> permutazioni(List<ErogatoreCandidato> elementi) {
        if (elementi.size() <= 1) {
            return List.of(elementi);
        }
        List<List<ErogatoreCandidato>> risultato = new ArrayList<>();
        for (int i = 0; i < elementi.size(); i++) {
            var resto = new ArrayList<>(elementi);
            var primo = resto.remove(i);
            for (var coda : permutazioni(resto)) {
                var permutazione = new ArrayList<ErogatoreCandidato>();
                permutazione.add(primo);
                permutazione.addAll(coda);
                risultato.add(Collections.unmodifiableList(permutazione));
            }
        }
        return risultato;
    }
}
