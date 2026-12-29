package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.shared.AccessoNegatoException;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.utenze.api.NomiAccountApi;
import it.unina.picus.utenze.api.NomiAccountApi.Nominativo;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import it.unina.picus.utenze.interno.applicazione.AmministrazioneUtenze.AccountAmministrativo;
import it.unina.picus.utenze.interno.applicazione.AmministrazioneUtenze.Creazione;
import it.unina.picus.utenze.interno.applicazione.AmministrazioneUtenze.Invito;
import it.unina.picus.utenze.interno.applicazione.ElencoAccountBanco.RicercaAccount;
import it.unina.picus.utenze.interno.dominio.ReferenteOpt;

/**
 * Elenco Account del Banco su PostgreSQL: ricerca, filtri e ordine valgono su tutto l'elenco e il server restituisce
 * solo la pagina chiesta, con il totale e i conteggi per stato di tutti gli account.
 */
@IntegrazionePostgresql
@DisplayName("Elenco Account del Banco su PostgreSQL")
class ElencoAccountBancoPostgresTest {

    @Autowired
    private ElencoAccountBanco elenco;

    @Autowired
    private NomiAccountApi nomiAccount;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transazioni;

    private DatiSintetici dati;
    private UUID banco;
    private UUID mensa;
    private UUID caritas;
    private UUID anna;
    private UUID luca;

    @BeforeEach
    void prepara() {
        svuotaDati();
        dati = new DatiSintetici(jdbc);
        banco = dati.banco("Banco di prova");
        mensa = dati.opt("Mensa San Gennaro", "portici");
        caritas = dati.opt("caritas diocesana", "napoli");
        luca = dati.operatore("Luca Verdi", "ESTERNO_PAGATO_BANCO", "pozzuoli", false);
        anna = dati.operatore("Anna Bianchi", "INTERNO_BANCO", "napoli", false);
        dati.impostaStatoAccount(luca, "REVOCATO");
    }

    private IdentitaAutenticata bancoAttore() {
        return new IdentitaAutenticata(banco, RuoloUtente.BANCO);
    }

    @AfterEach
    void svuotaDati() {
        new TransactionTemplate(transazioni).executeWithoutResult(stato -> new DatiSintetici(jdbc).svuota());
    }

    @Test
    @DisplayName("Solo il Banco legge elenco, conteggi e comuni: un'altra identità è respinta dal servizio")
    void soloIlBanco() {
        IdentitaAutenticata opt = new IdentitaAutenticata(mensa, RuoloUtente.OPT);
        IdentitaAutenticata operatore = new IdentitaAutenticata(anna, RuoloUtente.OPERATORE);

        assertThatThrownBy(() -> elenco.cerca(opt, RicercaAccount.PRIMA_PAGINA))
                .isInstanceOf(AccessoNegatoException.class);
        assertThatThrownBy(() -> elenco.contaPerStato(operatore)).isInstanceOf(AccessoNegatoException.class);
        assertThatThrownBy(() -> elenco.altriComuni(opt, Set.of(anna))).isInstanceOf(AccessoNegatoException.class);
        assertThatThrownBy(() -> elenco.cerca(null, RicercaAccount.PRIMA_PAGINA))
                .isInstanceOf(AccessoNegatoException.class);
    }

    @Test
    @DisplayName("Senza filtri: prima le OPT e poi gli operatori, ciascun gruppo per nome; il Banco non compare")
    void ordineEdEsclusioneDelBanco() {
        Pagina<AccountAmministrativo> pagina = elenco.cerca(bancoAttore(), RicercaAccount.PRIMA_PAGINA);

        assertThat(id(pagina)).containsExactly(caritas, mensa, anna, luca);
        assertThat(pagina.totale()).isEqualTo(4);
        assertThat(pagina.elementi().getFirst().comuneCodice()).isEqualTo("napoli");
        assertThat(pagina.elementi().get(2).riferimento()).isEqualTo("INTERNO_BANCO");
    }

    @Test
    @DisplayName("Le pagine seguono lo stesso ordine e il totale conta tutto l'elenco")
    void pagine() {
        Pagina<AccountAmministrativo> seconda = elenco.cerca(bancoAttore(), new RicercaAccount("", null, null, new Paginazione(1, 3)));

        assertThat(id(seconda)).containsExactly(luca);
        assertThat(seconda.totale()).isEqualTo(4);
        assertThat(seconda.pagina()).isEqualTo(1);
        assertThat(elenco.cerca(bancoAttore(), new RicercaAccount("", null, null, new Paginazione(2, 3))).elementi()).isEmpty();
    }

    @Test
    @DisplayName("Il testo si cerca in nome, email, codice struttura, tipologia e nome del comune, su tutte le pagine")
    void ricercaSuTuttoLElenco() {
        assertThat(id(cerca("CARITAS"))).containsExactly(caritas);
        assertThat(id(cerca(mensa.toString().substring(0, 8)))).containsExactly(mensa);
        assertThat(id(cerca("esterno_pagato"))).containsExactly(luca);
        assertThat(id(cerca("Napol"))).containsExactly(caritas, anna);
        assertThat(id(cerca("pozzuoli"))).containsExactly(luca);
        assertThat(cerca("nap%li").elementi()).isEmpty();
        assertThat(cerca("nap_li").elementi()).isEmpty();
    }

    @Test
    @DisplayName("Un operatore si trova anche per i comuni in cui lavora oltre a quello del Banco, una volta sola")
    void ricercaPerComuneDiLavoro() {
        dati.comuniDiLavoro(anna, "portici", "pozzuoli");

        assertThat(id(cerca("portici"))).containsExactly(mensa, anna);
        assertThat(id(cerca("pozzuoli"))).containsExactly(anna, luca);
        assertThat(id(cerca("Anna Pozzuoli"))).containsExactly(anna);
        assertThat(cerca("pozzuoli").totale()).isEqualTo(2);
    }

    @Test
    @DisplayName("Il pannello legge i comuni di lavoro degli operatori per nome, in ordine alfabetico")
    void altriComuniPerNome() {
        dati.comuniDiLavoro(anna, "pozzuoli", "portici");

        assertThat(elenco.altriComuni(bancoAttore(), Set.of(anna, luca, mensa)))
                .containsExactly(Map.entry(anna, List.of("Portici", "Pozzuoli")));
        assertThat(elenco.altriComuni(bancoAttore(), Set.of())).isEmpty();
    }

    @Test
    @DisplayName("Oltre cinque anni dalla revoca i comuni di lavoro non si leggono né si cercano; entro i cinque anni sì")
    void comuniDiLavoroConLaConservazione() {
        dati.comuniDiLavoro(luca, "portici");
        dati.comuniDiLavoro(anna, "pozzuoli");
        revocatoDa(luca, 6);
        revocatoDa(anna, 4);

        assertThat(elenco.altriComuni(bancoAttore(), Set.of(anna, luca))).containsExactly(Map.entry(anna, List.of("Pozzuoli")));
        assertThat(id(cerca("portici"))).as("il comune di lavoro scaduto non trova Luca").containsExactly(mensa);
        assertThat(id(cerca("pozzuoli"))).as("Anna per il comune di lavoro, Luca per quello del Banco")
                .containsExactly(anna, luca);
        assertThat(cerca("portici").totale()).isEqualTo(1);
    }

    @Test
    @DisplayName("Oltre cinque anni dalla revoca il referente non si legge né si cerca; entro i cinque anni sì")
    void referenteConLaConservazione() {
        profilo(mensa, "Maria", "Bianchini", "081 555 0123");
        profilo(caritas, "Marta", "Bianchini", null);
        revocatoDa(mensa, 6);
        revocatoDa(caritas, 4);

        assertThat(id(cerca("bianchini"))).containsExactly(caritas);
        assertThat(cerca("bianchini").totale()).isEqualTo(1);
        assertThat(id(cerca("maria"))).isEmpty();
        assertThat(id(cerca("bianchini napoli"))).as("più parole insieme").containsExactly(caritas);
        AccountAmministrativo scaduta = cerca("gennaro portici").elementi().getFirst();
        assertThat(scaduta.id()).as("i dati scelti dal Banco restano cercabili").isEqualTo(mensa);
        assertThat(scaduta.referente()).isNull();
        assertThat(cerca("caritas").elementi().getFirst().referente())
                .isEqualTo(new ReferenteOpt("Marta", "Bianchini", null));
    }

    @Test
    @DisplayName("Ogni parola deve comparire in un campo della riga, anche in campi diversi, senza maiuscole né accenti")
    void piuParoleSenzaAccenti() {
        UUID giulia = dati.operatore("Giulia Róssi", "INTERNO_BANCO", "napoli", false);
        UUID carita = dati.operatore("Paolo Neri", "INTERNO_BANCO", "063090", false);

        assertThat(id(cerca("rossi napoli"))).containsExactly(giulia);
        assertThat(id(cerca("NAPOLI   róssi giulia"))).containsExactly(giulia);
        assertThat(id(cerca("rossi pozzuoli"))).isEmpty();
        assertThat(id(cerca("carita"))).containsExactly(caritas, carita);
        assertThat(id(cerca("maria CARITÀ"))).containsExactly(carita);
        assertThat(id(cerca("verdi revocato"))).containsExactly(luca);
        assertThat(id(cerca("operatore attivo napoli"))).containsExactly(anna, giulia);
        assertThat(id(cerca("opt napoli"))).containsExactly(caritas);
        assertThat(cerca("rossi napoli").totale()).isEqualTo(1);
        assertThat(cerca("ross% napoli").elementi()).isEmpty();
        assertThat(cerca("r_ssi napoli").elementi()).isEmpty();
        assertThat(nomiAccount.cercaPerNome("ROSSI", RuoloUtente.OPERATORE)).containsExactly(giulia);
    }

    @Test
    @DisplayName("Un nome salvato come lettera più accento combinante si trova come quello con la lettera accentata unica")
    void accentiScomposti() {
        String scomposto = Normalizer.normalize("Giulia Róssi", Normalizer.Form.NFD);
        UUID giulia = dati.operatore(scomposto, "INTERNO_BANCO", "napoli", false);
        UUID omonima = dati.operatore(Normalizer.normalize("Giulia Róssi", Normalizer.Form.NFC), "INTERNO_BANCO",
                "portici", false);

        assertThat(jdbc.queryForObject("select nome from utenze_account where id = ?", String.class, giulia))
                .isEqualTo(scomposto).hasSize(13);
        assertThat(id(cerca("rossi"))).containsExactlyInAnyOrder(giulia, omonima);
        assertThat(id(cerca("Róssi"))).containsExactlyInAnyOrder(giulia, omonima);
        assertThat(id(cerca(Normalizer.normalize("RÓSSI", Normalizer.Form.NFD)))).containsExactlyInAnyOrder(giulia, omonima);
        assertThat(id(cerca("rossi napoli"))).containsExactly(giulia);
        assertThat(nomiAccount.cercaPerNome("rossi", RuoloUtente.OPERATORE)).containsExactlyInAnyOrder(giulia, omonima);
        assertThat(cerca("ross% napoli").elementi()).isEmpty();
        assertThat(cerca("r_ssi napoli").elementi()).isEmpty();
        assertThat(cerca("giulia r!ssi").elementi()).isEmpty();
    }

    @Test
    @DisplayName("Un nome greco si trova nella stessa grafia in cui è salvato, anche con la sigma finale")
    void nomiNonLatini() {
        UUID maiuscolo = dati.operatore("ΝΙΚΟΣ ΠΑΠΑΔΟΠΟΥΛΟΣ", "INTERNO_BANCO", "napoli", false);
        UUID minuscolo = dati.operatore("Νίκος Γεωργίου", "INTERNO_BANCO", "portici", false);

        assertThat(id(cerca("ΝΙΚΟΣ"))).containsExactlyInAnyOrder(maiuscolo, minuscolo);
        assertThat(id(cerca("ΝΙΚΟΣ ΠΑΠΑΔΟΠΟΥΛΟΣ"))).containsExactly(maiuscolo);
        assertThat(id(cerca("Νίκος Γεωργίου"))).containsExactly(minuscolo);
        assertThat(id(cerca("νικος"))).containsExactlyInAnyOrder(maiuscolo, minuscolo);
        assertThat(id(cerca("νικοσ portici"))).containsExactly(minuscolo);
        assertThat(nomiAccount.cercaPerNome("ΝΙΚΟΣ", RuoloUtente.OPERATORE)).containsExactlyInAnyOrder(maiuscolo, minuscolo);
        assertThat(cerca("ν_κος").elementi()).isEmpty();
        assertThat(cerca("νικ% napoli").elementi()).isEmpty();
        assertThat(cerca("ν!κος").elementi()).isEmpty();
    }

    @Test
    @DisplayName("Un nome arabo si trova con o senza vocali brevi, come nel filtro delle pagine")
    void nomiArabi() {
        UUID vocalizzato = dati.operatore("مُحَمَّد علي", "INTERNO_BANCO", "napoli", false);
        UUID semplice = dati.operatore("محمد حسن", "INTERNO_BANCO", "portici", false);

        assertThat(id(cerca("محمد"))).containsExactlyInAnyOrder(vocalizzato, semplice);
        assertThat(id(cerca("مُحَمَّد"))).containsExactlyInAnyOrder(vocalizzato, semplice);
        assertThat(id(cerca("محمد علي"))).containsExactly(vocalizzato);
        assertThat(id(cerca("مُحَمَّد portici"))).containsExactly(semplice);
        assertThat(nomiAccount.cercaPerNome("محمد", RuoloUtente.OPERATORE))
                .containsExactlyInAnyOrder(vocalizzato, semplice);
        assertThat(cerca("محمد_").elementi()).isEmpty();
    }

    @Test
    @DisplayName("I nominativi indicano riferimento, stato e omonimi dello stesso ruolo, anche revocati")
    void nominativi() {
        UUID omonimo = dati.operatore("LUCA verdi", "INTERNO_BANCO", "napoli", false);
        UUID optOmonima = dati.opt("Anna Bianchi", "portici");

        assertThat(nomiAccount.nominativi(Set.of(luca, anna, omonimo, mensa, UUID.randomUUID())))
                .containsOnly(
                        Map.entry(luca, new Nominativo("Luca Verdi", "ESTERNO_PAGATO_BANCO", StatoUtenza.REVOCATO, true)),
                        Map.entry(omonimo, new Nominativo("LUCA verdi", "INTERNO_BANCO", StatoUtenza.ATTIVO, true)),
                        Map.entry(anna, new Nominativo("Anna Bianchi", "INTERNO_BANCO", StatoUtenza.ATTIVO, false)),
                        Map.entry(mensa, new Nominativo("Mensa San Gennaro",
                                "S-" + mensa.toString().replace("-", "").substring(0, 20), StatoUtenza.ATTIVO, false)));
        assertThat(nomiAccount.nominativi(Set.of(optOmonima)).get(optOmonima).omonimo()).isFalse();
        assertThat(nomiAccount.nominativi(Set.of())).isEmpty();
    }

    @Test
    @DisplayName("Ruolo e stato filtrano tutto l'elenco e si combinano con il testo")
    void filtri() {
        assertThat(id(elenco.cerca(bancoAttore(), new RicercaAccount("", RuoloUtente.OPERATORE, null, Paginazione.PRIMA))))
                .containsExactly(anna, luca);
        assertThat(id(elenco.cerca(bancoAttore(), new RicercaAccount("", null, StatoUtenza.REVOCATO, Paginazione.PRIMA))))
                .containsExactly(luca);
        assertThat(id(elenco.cerca(bancoAttore(), new RicercaAccount("napoli", RuoloUtente.OPT, StatoUtenza.ATTIVO, Paginazione.PRIMA))))
                .containsExactly(caritas);
        assertThatThrownBy(() -> new RicercaAccount("", RuoloUtente.BANCO, null, Paginazione.PRIMA))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("I conteggi per stato riguardano tutti gli account di OPT e operatori, anche gli stati senza account")
    void conteggiPerStato() {
        assertThat(elenco.contaPerStato(bancoAttore())).containsExactlyInAnyOrderEntriesOf(Map.of(
                StatoUtenza.ATTIVO, 3L, StatoUtenza.IN_ATTESA_DI_ATTIVAZIONE, 0L, StatoUtenza.REVOCATO, 1L));
    }

    @Test
    @DisplayName("Ogni riga dice quando e da chi è nato l'account e qual è l'ultimo link di attivazione ancora da usare")
    void creazioneEInvito() {
        Instant creata = Instant.parse("2026-11-02T09:30:00Z");
        jdbc.update("update utenze_account set creato_il = ?, creato_da = ? where id = ?",
                Timestamp.from(creata), banco, mensa);
        jdbc.update("update utenze_account set creato_il = null where id = ?", caritas);
        dati.impostaStatoAccount(anna, "IN_ATTESA_DI_ATTIVAZIONE");
        Instant primo = Instant.parse("2026-12-01T08:00:00Z");
        Instant secondo = Instant.parse("2026-12-03T10:15:00Z");
        link(anna, 1, primo, null);
        link(anna, 2, secondo, null);
        link(luca, 1, primo, primo.plus(Duration.ofHours(1)));

        Map<UUID, AccountAmministrativo> righe = cerca("").elementi().stream()
                .collect(Collectors.toMap(AccountAmministrativo::id, account -> account));

        assertThat(righe.get(mensa).creazione()).isEqualTo(new Creazione(creata, "Banco di prova"));
        assertThat(righe.get(caritas).creazione()).as("account nato prima che si registrasse")
                .isEqualTo(new Creazione(null, null));
        assertThat(righe.get(anna).invito()).as("vale solo l'ultimo link emesso")
                .isEqualTo(new Invito(secondo, secondo.plus(Duration.ofHours(72))));
        assertThat(righe.get(luca).invito()).as("ultimo link già usato").isNull();
        assertThat(righe.get(mensa).invito()).as("nessun link").isNull();
    }

    @Test
    @DisplayName("I recapiti del profilo arrivano nella riga insieme a provenienza, link di attivazione e revoca")
    void profiloCreazioneInvitoERevocaInsieme() {
        profilo(mensa, "Maria", "Esposito", "081 555 0123");
        profilo(caritas, "Luca", "Russo", null);
        Instant creata = Instant.parse("2026-11-02T09:30:00Z");
        jdbc.update("update utenze_account set creato_il = ?, creato_da = ? where id = ?",
                Timestamp.from(creata), banco, mensa);
        dati.impostaStatoAccount(mensa, "IN_ATTESA_DI_ATTIVAZIONE");
        Instant inviato = Instant.parse("2026-12-05T08:12:00Z");
        link(mensa, 1, inviato, null);
        Instant revocata = Instant.now().minus(Duration.ofDays(10)).truncatedTo(ChronoUnit.SECONDS);
        jdbc.update("update utenze_account set stato = 'REVOCATO', revocato_il = ? where id = ?",
                Timestamp.from(revocata), caritas);
        UUID senzaProfilo = dati.opt("Parrocchia del Carmine", "napoli");

        Map<UUID, AccountAmministrativo> righe = cerca("").elementi().stream()
                .collect(Collectors.toMap(AccountAmministrativo::id, account -> account));

        AccountAmministrativo daAttivare = righe.get(mensa);
        assertThat(daAttivare.referente())
                .isEqualTo(new ReferenteOpt("Maria", "Esposito", "081 555 0123"));
        assertThat(daAttivare.creazione()).isEqualTo(new Creazione(creata, "Banco di prova"));
        assertThat(daAttivare.invito()).isEqualTo(new Invito(inviato, inviato.plus(Duration.ofHours(72))));
        assertThat(daAttivare.revoca()).isNull();
        AccountAmministrativo revocato = righe.get(caritas);
        assertThat(revocato.referente()).isEqualTo(new ReferenteOpt("Luca", "Russo", null));
        assertThat(revocato.revoca().il()).isEqualTo(revocata);
        assertThat(revocato.revoca().profiloConservato()).isTrue();
        assertThat(revocato.invito()).isNull();
        assertThat(righe.get(senzaProfilo).referente()).isNull();
    }

    @Test
    @DisplayName("Gli altri moduli trovano gli account di un ruolo per nome, anche revocati, senza caratteri jolly")
    void ricercaPerNomeDegliAltriModuli() {
        assertThat(nomiAccount.cercaPerNome("ERDI", RuoloUtente.OPERATORE)).containsExactly(luca);
        assertThat(nomiAccount.cercaPerNome("a", RuoloUtente.OPT)).containsExactlyInAnyOrder(mensa, caritas);
        assertThat(nomiAccount.cercaPerNome("Verdi", RuoloUtente.OPT)).isEmpty();
        assertThat(nomiAccount.cercaPerNome("%", RuoloUtente.OPERATORE)).isEmpty();
        assertThat(nomiAccount.cercaPerNome("banco", RuoloUtente.BANCO)).hasSize(1);
    }

    private void profilo(UUID opt, String nome, String cognome, String telefono) {
        jdbc.update("""
                update utenze_profili_opt
                set referente_nome = ?, referente_cognome = ?, referente_telefono = ?
                where account_id = ?
                """, nome, cognome, telefono, opt);
    }

    private void link(UUID account, long ordine, Instant emesso, Instant usato) {
        jdbc.update("""
                insert into utenze_token_attivazione
                    (id, account_id, token_hash, scadenza, creato_il, usato_il, da_importazione_opt, ordine_emissione)
                values (?, ?, ?, ?, ?, ?, false, ?)
                """, UUID.randomUUID(), account, UUID.randomUUID().toString(),
                Timestamp.from(emesso.plus(Duration.ofHours(72))), Timestamp.from(emesso),
                usato == null ? null : Timestamp.from(usato), ordine);
    }

    private Pagina<AccountAmministrativo> cerca(String testo) {
        return elenco.cerca(bancoAttore(), new RicercaAccount(testo, null, null, Paginazione.PRIMA));
    }

    /** Account revocato da tanti anni quanti indicati, come se la revoca fosse avvenuta allora. */
    private void revocatoDa(UUID account, int anni) {
        Instant revoca = Instant.now().atZone(java.time.ZoneOffset.UTC).minusYears(anni).toInstant()
                .truncatedTo(ChronoUnit.SECONDS);
        jdbc.update("update utenze_account set stato = 'REVOCATO', revocato_il = ? where id = ?",
                Timestamp.from(revoca), account);
    }

    private static List<UUID> id(Pagina<AccountAmministrativo> pagina) {
        return pagina.elementi().stream().map(AccountAmministrativo::id).toList();
    }
}
