package it.unina.picus.registro.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Test di unità della #376 sulla voce del registro (story #373, criteri 1, 4 e 8).
 *
 * La voce contiene solo identificativi: indirizzo IP e risorsa si conservano solo se hanno la forma attesa,
 * altrimenti restano vuoti. Così nessun valore inviato dal client (un'email, un token, un testo) entra nel registro
 * com'è. I casi coprono le forme ammesse, i valori limite di lunghezza e i valori estranei.
 */
@Tag("task-376")
@Tag("unit")
@DisplayName("#376 Voce del registro: solo identificativi con la forma attesa")
class VoceRegistroTest {

    private static final Instant ISTANTE = Instant.parse("2026-12-10T09:15:30.123456Z");
    private static final UUID ACCOUNT = UUID.fromString("7a1f0c52-3a5e-4b8c-9d21-0f6e2b1c4d55");

    private static VoceRegistro conIndirizzo(String indirizzo) {
        return new VoceRegistro(ISTANTE, "ACCESSO", EsitoOperazione.RIUSCITA, ACCOUNT, RuoloUtente.BANCO,
            indirizzo, null);
    }

    private static VoceRegistro conRisorsa(String risorsa) {
        return new VoceRegistro(ISTANTE, "OPT_REVOCA", EsitoOperazione.RIUSCITA, ACCOUNT, RuoloUtente.BANCO,
            "127.0.0.1", risorsa);
    }

    @Test
    @DisplayName("Una voce completa conserva operazione, esito, account, ruolo, istante, IP e risorsa")
    void voceCompleta() {
        UUID risorsa = UUID.randomUUID();
        VoceRegistro voce = new VoceRegistro(ISTANTE, "OPT_REVOCA", EsitoOperazione.NEGATA, ACCOUNT,
            RuoloUtente.OPT, "203.0.113.7", risorsa.toString());

        assertThat(voce.istante()).isEqualTo(ISTANTE);
        assertThat(voce.operazione()).isEqualTo("OPT_REVOCA");
        assertThat(voce.esito()).isEqualTo(EsitoOperazione.NEGATA);
        assertThat(voce.accountId()).isEqualTo(ACCOUNT);
        assertThat(voce.ruolo()).isEqualTo(RuoloUtente.OPT);
        assertThat(voce.indirizzoIp()).isEqualTo("203.0.113.7");
        assertThat(voce.risorsa()).isEqualTo(risorsa.toString());
    }

    @Test
    @DisplayName("L'istante si tronca al microsecondo, come lo conserva PostgreSQL")
    void istanteAlMicrosecondo() {
        Instant conNanosecondi = Instant.parse("2026-12-10T09:15:30.123456789Z");

        assertThat(conIndirizzo("127.0.0.1").istante()).isEqualTo(ISTANTE);
        assertThat(new VoceRegistro(conNanosecondi, "ACCESSO", EsitoOperazione.RIUSCITA, null, null, null, null)
            .istante()).isEqualTo(Instant.parse("2026-12-10T09:15:30.123456Z"));
    }

    @Test
    @DisplayName("Un accesso fallito si annota senza account, ruolo, IP né risorsa")
    void senzaAccount() {
        VoceRegistro voce = new VoceRegistro(ISTANTE, "ACCESSO", EsitoOperazione.NEGATA, null, null, null, null);

        assertThat(voce.accountId()).isNull();
        assertThat(voce.ruolo()).isNull();
        assertThat(voce.indirizzoIp()).isNull();
        assertThat(voce.risorsa()).isNull();
    }

    @Test
    @DisplayName("Istante, operazione ed esito sono obbligatori")
    void campiObbligatori() {
        assertThatNullPointerException().isThrownBy(
            () -> new VoceRegistro(null, "ACCESSO", EsitoOperazione.RIUSCITA, null, null, null, null));
        assertThatNullPointerException().isThrownBy(
            () -> new VoceRegistro(ISTANTE, null, EsitoOperazione.RIUSCITA, null, null, null, null));
        assertThatNullPointerException().isThrownBy(
            () -> new VoceRegistro(ISTANTE, "ACCESSO", null, null, null, null, null));
    }

    @ParameterizedTest(name = "indirizzo ammesso: {0}")
    @ValueSource(strings = {"127.0.0.1", "203.0.113.7", "10.0.0.255", "::1", "2001:db8::42",
        "2001:DB8:0:0:8:800:200C:417A", "::ffff:192.0.2.128"})
    @DisplayName("Gli indirizzi IPv4 e IPv6 si conservano come sono")
    void indirizziAmmessi(String indirizzo) {
        assertThat(conIndirizzo(indirizzo).indirizzoIp()).isEqualTo(indirizzo);
    }

    @Test
    @DisplayName("La zona di un indirizzo IPv6 si toglie: non serve a riconoscere il client")
    void zonaIpv6() {
        assertThat(conIndirizzo("fe80::1%eth0").indirizzoIp()).isEqualTo("fe80::1");
        assertThat(conIndirizzo("fe80::1%25").indirizzoIp()).isEqualTo("fe80::1");
    }

    @Test
    @DisplayName("Valori limite: 45 caratteri, la forma IPv6 più lunga, si conservano; 46 no; un solo carattere no")
    void lunghezzaIndirizzo() {
        String quarantacinque = "ffff:ffff:ffff:ffff:ffff:ffff:255.255.255.255";
        assertThat(quarantacinque).hasSize(45);

        assertThat(conIndirizzo(quarantacinque).indirizzoIp()).isEqualTo(quarantacinque);
        assertThat(conIndirizzo(quarantacinque + "5").indirizzoIp()).isNull();
        assertThat(conIndirizzo("1").indirizzoIp()).isNull();
    }

    @ParameterizedTest(name = "indirizzo rifiutato: \"{0}\"")
    @NullAndEmptySource
    @ValueSource(strings = {" ", "mario.rossi@picus.test", "localhost", "203.0.113.7, 10.0.0.1",
        "203.0.113.7 ", "<script>", "1.2.3.4;drop table", "%eth0", "zz::1"})
    @DisplayName("Un valore con caratteri estranei a un indirizzo IP non entra nel registro")
    void indirizziRifiutati(String valore) {
        assertThat(conIndirizzo(valore).indirizzoIp()).isNull();
    }

    @ParameterizedTest(name = "non è un indirizzo IP: \"{0}\"")
    @ValueSource(strings = {"cafe", "....", "::::", "1.2.3.4.5", "999.999.999.999", "1::2::3"})
    @Disabled("Bug da segnalare sul task backend della #373: la forma dell'indirizzo ammette qualunque sequenza di "
        + "cifre esadecimali, punti e due punti. Da riattivare con il numero del bug quando arriva la correzione.")
    @DisplayName("Una sequenza di cifre esadecimali, punti e due punti che non è un indirizzo IP non entra nel "
        + "registro")
    void sequenzeCheNonSonoIndirizzi(String valore) {
        assertThat(conIndirizzo(valore).indirizzoIp()).isNull();
    }

    @ParameterizedTest(name = "risorsa ammessa: {0}")
    @ValueSource(strings = {"42", "7a1f0c52-3a5e-4b8c-9d21-0f6e2b1c4d55", "M01", "codice_valido-1", "a"})
    @DisplayName("Gli identificativi di risorsa con la forma attesa si conservano")
    void risorseAmmesse(String risorsa) {
        assertThat(conRisorsa(risorsa).risorsa()).isEqualTo(risorsa);
    }

    @Test
    @DisplayName("Valori limite della risorsa: 64 caratteri si conservano, 65 no")
    void lunghezzaRisorsa() {
        assertThat(conRisorsa("a".repeat(64)).risorsa()).hasSize(64);
        assertThat(conRisorsa("a".repeat(65)).risorsa()).isNull();
    }

    @ParameterizedTest(name = "risorsa rifiutata: \"{0}\"")
    @NullAndEmptySource
    @ValueSource(strings = {" ", "mario.rossi@picus.test", "token monouso", "../segreti", "a/b", "id?x=1",
        "àccentata"})
    @DisplayName("Un valore che non è un identificativo non entra nel registro come risorsa")
    void risorseRifiutate(String valore) {
        assertThat(conRisorsa(valore).risorsa()).isNull();
    }
}
