package it.unina.picus.comunicazioni.interno.persistenza;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.CategoriaNotifica;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.Notifica;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioNotifiche;
import it.unina.picus.comunicazioni.interno.dominio.FiltroNotifiche;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.Paginazione;

/**
 * Test di integrazione della #385 sull'archivio delle notifiche su PostgreSQL 17 (story #382, criteri 1, 3, 4 e 7).
 *
 * Le notifiche si scrivono con SQL nella tabella degli avvisi operativi, con istanti scelti dal test, e si leggono
 * con l'archivio dell'applicazione. Si verificano: ordine dalla più recente (a parità di istante per identificativo),
 * limite al destinatario, esclusione della risposta tardiva, filtri per categoria e per stato di lettura, pagine e
 * conteggi, lettura di una notifica che conserva l'istante della prima lettura e lettura di tutte con il limite
 * «fino», sempre e solo sulle notifiche dell'account indicato.
 */
@IntegrazionePostgresql
@Tag("task-385")
@DisplayName("#385 Archivio delle notifiche su PostgreSQL")
class ArchivioNotificheJdbcIntegrazioneTest {

    private static final Instant T0 = Instant.parse("2026-11-02T08:00:00.123456Z");
    private static final Paginazione TUTTE = new Paginazione(0, 100);

    @Autowired
    private ArchivioNotifiche archivio;
    @Autowired
    private JdbcTemplate jdbc;

    private DatiSintetici dati;
    private UUID opt;
    private UUID altraOpt;
    private UUID titolare;
    private long misura;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        opt = dati.opt("OPT Aurora", "napoli");
        altraOpt = dati.opt("OPT Borea", "napoli");
        titolare = dati.opt("OPT titolare", "napoli");
        misura = dati.misura("M01");
    }

    @AfterEach
    void ripristina() {
        dati.svuota();
    }

    /** Notifica su una pratica nuova, registrata T0 più i minuti indicati. */
    private UUID sullaPratica(UUID destinatario, TipoAvviso tipo, int minuti) {
        return sullaPratica(UUID.randomUUID(), destinatario, tipo, minuti);
    }

    /** Come sopra, con l'identificativo scelto dal test. */
    private UUID sullaPratica(UUID id, UUID destinatario, TipoAvviso tipo, int minuti) {
        UUID richiesta = dati.richiesta(titolare, misura, "napoli", "ANNULLATA", T0);
        jdbc.update("""
                insert into comunicazioni_avvisi_operativi
                    (id, richiesta_id, destinatario_id, tipo, registrato_il, nome_misura, comune_codice)
                values (?, ?, ?, ?, ?, 'Accoglienza e ascolto', 'napoli')
                """, id, richiesta, destinatario, tipo.name(), Timestamp.from(T0.plusSeconds(60L * minuti)));
        return id;
    }

    private UUID schedeComplete(UUID destinatario, int trimestre, int minuti) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into comunicazioni_avvisi_operativi (id, destinatario_id, tipo, registrato_il, anno, trimestre)
                values (?, ?, 'SCHEDE_TRIMESTRE_COMPLETE', ?, 2026, ?)
                """, id, destinatario, Timestamp.from(T0.plusSeconds(60L * minuti)), trimestre);
        return id;
    }

    private Instant lettaIl(UUID notifica) {
        Timestamp letta = jdbc.queryForObject("select letta_il from comunicazioni_avvisi_operativi where id = ?",
            Timestamp.class, notifica);
        return letta == null ? null : letta.toInstant();
    }

    private List<UUID> ids(UUID destinatario, FiltroNotifiche filtro) {
        return archivio.elenco(destinatario, filtro, TUTTE).stream().map(Notifica::id).toList();
    }

    @Test
    @DisplayName("Una notifica si rilegge con tipo, filtro, istante al microsecondo e soli riferimenti alla pratica")
    void notificaConservata() {
        UUID id = sullaPratica(opt, TipoAvviso.RICHIESTA_RIFIUTATA, 0);

        assertThat(archivio.elenco(opt, FiltroNotifiche.TUTTE, TUTTE)).singleElement().satisfies(n -> {
            assertThat(n.id()).isEqualTo(id);
            assertThat(n.tipo()).isEqualTo(TipoAvviso.RICHIESTA_RIFIUTATA);
            assertThat(n.categoria()).isEqualTo(CategoriaNotifica.RICHIESTE);
            assertThat(n.registrataIl()).isEqualTo(T0);
            assertThat(n.lettaIl()).isNull();
            assertThat(n.richiestaId()).isNotNull();
            assertThat(n.contattoId()).isNull();
            assertThat(n.comunicazioneId()).isNull();
            assertThat(n.anno()).isNull();
            assertThat(n.trimestre()).isNull();
            assertThat(n.nomeMisura()).isEqualTo("Accoglienza e ascolto");
            assertThat(n.comuneCodice()).isEqualTo("napoli");
        });
    }

    @Test
    @DisplayName("Le schede complete portano anno e trimestre e nessun riferimento a pratiche o comunicazioni")
    void schedeCompleteConservate() {
        schedeComplete(opt, 3, 0);

        assertThat(archivio.elenco(opt, FiltroNotifiche.TUTTE, TUTTE)).singleElement().satisfies(n -> {
            assertThat(n.categoria()).isEqualTo(CategoriaNotifica.MONITORAGGIO);
            assertThat(n.anno()).isEqualTo(2026);
            assertThat(n.trimestre()).isEqualTo(3);
            assertThat(n.richiestaId()).isNull();
            assertThat(n.nomeMisura()).isNull();
        });
    }

    @Test
    @DisplayName("L'elenco va dalla più recente; a parità di istante decide l'identificativo, in modo stabile")
    void ordine() {
        UUID prima = sullaPratica(opt, TipoAvviso.RICHIESTA_ANNULLATA, 0);
        UUID terza = sullaPratica(opt, TipoAvviso.ACCORDO_CONFERMATO, 10);
        UUID seconda = schedeComplete(opt, 2, 5);
        // Stesso istante: l'archivio ordina per id decrescente e PostgreSQL confronta gli uuid byte per byte,
        // quindi ...0002 viene prima di ...0001.
        UUID stessoIstanteMinore = sullaPratica(UUID.fromString("00000000-0000-4000-8000-000000000001"), opt,
            TipoAvviso.RICHIESTA_RIFIUTATA, 7);
        UUID stessoIstanteMaggiore = sullaPratica(UUID.fromString("00000000-0000-4000-8000-000000000002"), opt,
            TipoAvviso.RISPOSTA_DISPONIBILE, 7);

        assertThat(ids(opt, FiltroNotifiche.TUTTE))
            .containsExactly(terza, stessoIstanteMaggiore, stessoIstanteMinore, seconda, prima);
        assertThat(ids(opt, FiltroNotifiche.TUTTE)).isEqualTo(ids(opt, FiltroNotifiche.TUTTE));
    }

    @Test
    @DisplayName("Ogni account legge e conta solo le proprie notifiche")
    void soloLeProprie() {
        UUID mia = sullaPratica(opt, TipoAvviso.RICHIESTA_RIFIUTATA, 0);
        UUID altrui = sullaPratica(altraOpt, TipoAvviso.RICHIESTA_RIFIUTATA, 1);

        assertThat(ids(opt, FiltroNotifiche.TUTTE)).containsExactly(mia);
        assertThat(ids(altraOpt, FiltroNotifiche.TUTTE)).containsExactly(altrui);
        assertThat(archivio.conta(opt, FiltroNotifiche.TUTTE)).isEqualTo(1);
        assertThat(ids(UUID.randomUUID(), FiltroNotifiche.TUTTE)).isEmpty();
    }

    @Test
    @DisplayName("La risposta arrivata dopo il ritiro non compare nell'elenco, nei conteggi né nelle letture")
    void rispostaTardivaEsclusa() {
        UUID erogatrice = dati.opt("OPT erogatrice", "napoli");
        UUID richiesta = dati.richiesta(titolare, misura, "napoli", "ANNULLATA", T0);
        UUID contatto = UUID.randomUUID();
        jdbc.update("""
                insert into richieste_contatti_disponibilita (id, richiesta_id, erogatore_id, ambito, nome_misura,
                                                              inviato_il, esito)
                values (?, ?, ?, 'STESSO_COMUNE', 'Accoglienza e ascolto', ?, 'RITIRATO')
                """, contatto, richiesta, erogatrice, Timestamp.from(T0));
        UUID tardiva = UUID.randomUUID();
        jdbc.update("""
                insert into comunicazioni_avvisi_operativi (id, richiesta_id, contatto_id, destinatario_id, tipo,
                                                            registrato_il)
                values (?, ?, ?, ?, 'RISPOSTA_TARDIVA', ?)
                """, tardiva, richiesta, contatto, erogatrice, Timestamp.from(T0));

        assertThat(ids(erogatrice, FiltroNotifiche.TUTTE)).isEmpty();
        assertThat(archivio.conta(erogatrice, new FiltroNotifiche(null, true))).isZero();
        assertThat(archivio.segnaLetta(erogatrice, tardiva, T0.plusSeconds(60))).isFalse();
        assertThat(archivio.segnaTutteLette(erogatrice, new FiltroNotifiche(null, true), T0.plusSeconds(60),
            T0.plusSeconds(60))).isZero();
        assertThat(lettaIl(tardiva)).isNull();
    }

    @Test
    @DisplayName("Ogni filtro trova solo i tipi della sua categoria; «Solo non lette» toglie quelle lette")
    void filtri() {
        UUID richieste = sullaPratica(opt, TipoAvviso.RICHIESTA_RIFIUTATA, 0);
        UUID disponibilita = sullaPratica(opt, TipoAvviso.RISPOSTA_NON_DISPONIBILE, 1);
        UUID monitoraggio = schedeComplete(opt, 1, 2);
        UUID richiesteLetta = sullaPratica(opt, TipoAvviso.ACCORDO_CONFERMATO, 3);
        archivio.segnaLetta(opt, richiesteLetta, T0.plusSeconds(600));

        assertThat(ids(opt, new FiltroNotifiche(CategoriaNotifica.RICHIESTE, false)))
            .containsExactly(richiesteLetta, richieste);
        assertThat(ids(opt, new FiltroNotifiche(CategoriaNotifica.RICHIESTE, true))).containsExactly(richieste);
        assertThat(ids(opt, new FiltroNotifiche(CategoriaNotifica.DISPONIBILITA, false)))
            .containsExactly(disponibilita);
        assertThat(ids(opt, new FiltroNotifiche(CategoriaNotifica.MONITORAGGIO, false))).containsExactly(monitoraggio);
        assertThat(ids(opt, new FiltroNotifiche(CategoriaNotifica.COMUNICAZIONI, false))).isEmpty();
        assertThat(ids(opt, new FiltroNotifiche(null, true))).containsExactly(monitoraggio, disponibilita, richieste);
        assertThat(archivio.conta(opt, new FiltroNotifiche(null, true))).isEqualTo(3);
        assertThat(archivio.conta(opt, new FiltroNotifiche(CategoriaNotifica.RICHIESTE, false))).isEqualTo(2);
    }

    @Test
    @DisplayName("Le pagine si susseguono senza ripetizioni né buchi; oltre l'ultima la pagina è vuota")
    void pagine() {
        for (int i = 0; i < 5; i++) {
            sullaPratica(opt, TipoAvviso.RICHIESTA_ANNULLATA, i);
        }
        List<UUID> tutte = ids(opt, FiltroNotifiche.TUTTE);

        List<UUID> prima = archivio.elenco(opt, FiltroNotifiche.TUTTE, new Paginazione(0, 2)).stream()
            .map(Notifica::id).toList();
        List<UUID> seconda = archivio.elenco(opt, FiltroNotifiche.TUTTE, new Paginazione(1, 2)).stream()
            .map(Notifica::id).toList();
        List<UUID> terza = archivio.elenco(opt, FiltroNotifiche.TUTTE, new Paginazione(2, 2)).stream()
            .map(Notifica::id).toList();

        assertThat(prima).containsExactlyElementsOf(tutte.subList(0, 2));
        assertThat(seconda).containsExactlyElementsOf(tutte.subList(2, 4));
        assertThat(terza).containsExactlyElementsOf(tutte.subList(4, 5));
        assertThat(archivio.elenco(opt, FiltroNotifiche.TUTTE, new Paginazione(3, 2))).isEmpty();
        assertThat(archivio.conta(opt, FiltroNotifiche.TUTTE)).isEqualTo(5);
    }

    @Test
    @DisplayName("Aprire una notifica la segna letta; aprirla di nuovo conserva l'istante della prima lettura")
    void segnaLetta() {
        UUID id = sullaPratica(opt, TipoAvviso.RICHIESTA_RIFIUTATA, 0);
        Instant prima = T0.plusSeconds(120);

        assertThat(archivio.segnaLetta(opt, id, prima)).isTrue();
        assertThat(archivio.segnaLetta(opt, id, prima.plusSeconds(3600))).isTrue();

        assertThat(lettaIl(id)).isEqualTo(prima);
        assertThat(archivio.conta(opt, new FiltroNotifiche(null, true))).isZero();
    }

    @Test
    @DisplayName("La notifica di un altro account o inesistente non si segna e resta com'era")
    void segnaLettaAltrui() {
        UUID altrui = sullaPratica(altraOpt, TipoAvviso.RICHIESTA_RIFIUTATA, 0);

        assertThat(archivio.segnaLetta(opt, altrui, T0.plusSeconds(60))).isFalse();
        assertThat(archivio.segnaLetta(opt, UUID.randomUUID(), T0.plusSeconds(60))).isFalse();

        assertThat(lettaIl(altrui)).isNull();
        assertThat(archivio.conta(altraOpt, new FiltroNotifiche(null, true))).isEqualTo(1);
    }

    @Test
    @DisplayName("«Segna tutte come lette» arriva fino al limite incluso; le notifiche arrivate dopo restano non lette")
    void segnaTutteFinoAlLimite() {
        UUID vecchia = sullaPratica(opt, TipoAvviso.RICHIESTA_ANNULLATA, 0);
        UUID alLimite = sullaPratica(opt, TipoAvviso.RICHIESTA_RIFIUTATA, 5);
        UUID dopo = sullaPratica(opt, TipoAvviso.ACCORDO_CONFERMATO, 6);
        Instant ora = T0.plusSeconds(3600);

        int segnate = archivio.segnaTutteLette(opt, new FiltroNotifiche(null, true), T0.plusSeconds(300), ora);

        assertThat(segnate).isEqualTo(2);
        assertThat(lettaIl(vecchia)).isEqualTo(ora);
        assertThat(lettaIl(alLimite)).isEqualTo(ora);
        assertThat(lettaIl(dopo)).isNull();
    }

    @Test
    @DisplayName("«Segna tutte come lette» di una categoria non tocca le altre né le notifiche di altri account")
    void segnaTuttePerCategoria() {
        UUID richieste = sullaPratica(opt, TipoAvviso.RICHIESTA_RIFIUTATA, 0);
        UUID monitoraggio = schedeComplete(opt, 4, 1);
        UUID altrui = sullaPratica(altraOpt, TipoAvviso.RICHIESTA_RIFIUTATA, 2);
        Instant ora = T0.plusSeconds(3600);

        int segnate = archivio.segnaTutteLette(opt, new FiltroNotifiche(CategoriaNotifica.RICHIESTE, true), ora, ora);

        assertThat(segnate).isEqualTo(1);
        assertThat(lettaIl(richieste)).isEqualTo(ora);
        assertThat(lettaIl(monitoraggio)).isNull();
        assertThat(lettaIl(altrui)).isNull();
    }

    @Test
    @DisplayName("Le notifiche già lette non cambiano istante con «Segna tutte come lette» e non contano tra le segnate")
    void segnaTutteNonRiscriveLeLette() {
        UUID giaLetta = sullaPratica(opt, TipoAvviso.RICHIESTA_RIFIUTATA, 0);
        Instant primaLettura = T0.plusSeconds(60);
        archivio.segnaLetta(opt, giaLetta, primaLettura);
        Instant ora = T0.plusSeconds(3600);

        assertThat(archivio.segnaTutteLette(opt, new FiltroNotifiche(null, true), ora, ora)).isZero();
        assertThat(lettaIl(giaLetta)).isEqualTo(primaLettura);
    }
}
