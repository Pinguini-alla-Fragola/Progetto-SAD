package it.unina.picus.utenze.interno.dominio;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Dispositivo connesso (#532), come lo conserva l'{@link ArchivioDispositivi}. Ogni accesso riuscito registra il
 * proprio, senza una scelta dell'utente:
 * solo l'impronta del segreto del cookie, mai il segreto. Dopo una rotazione l'impronta di prima resta in
 * {@code improntaPrecedente}, con l'istante della rotazione.
 *
 * @param id identificativo del dispositivo, scritto anche nel cookie
 * @param accountId account connesso
 * @param impronta impronta SHA-256, in esadecimale, del segreto corrente
 * @param improntaPrecedente impronta del segreto sostituito dall'ultima rotazione, o {@code null}
 * @param ruotatoIl istante dell'ultima rotazione, o {@code null}
 * @param versioneCredenziali versione delle credenziali dell'account con cui il dispositivo vale
 * @param creatoIl istante dell'emissione
 * @param usatoIl istante dell'ultimo ripristino, o dell'emissione
 * @param scadenza istante dopo cui il dispositivo non vale più
 */
public record DispositivoConnesso(UUID id, UUID accountId, String impronta, String improntaPrecedente,
        Instant ruotatoIl, long versioneCredenziali, Instant creatoIl, Instant usatoIl, Instant scadenza) {

    public DispositivoConnesso {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(impronta, "impronta");
        Objects.requireNonNull(creatoIl, "creatoIl");
        Objects.requireNonNull(usatoIl, "usatoIl");
        Objects.requireNonNull(scadenza, "scadenza");
    }

    /** Un dispositivo appena registrato, senza rotazioni. */
    public static DispositivoConnesso nuovo(UUID accountId, String impronta, long versioneCredenziali, Instant ora,
            Duration durata) {
        return new DispositivoConnesso(UUID.randomUUID(), accountId, impronta, null, null, versioneCredenziali, ora,
                ora, ora.plus(durata));
    }

    /** Lo stesso dispositivo con un nuovo segreto e la scadenza spostata in avanti. */
    public DispositivoConnesso ruotato(String nuovaImpronta, Instant ora, Duration durata) {
        return new DispositivoConnesso(id, accountId, nuovaImpronta, impronta, ora, versioneCredenziali, creatoIl, ora,
                ora.plus(durata));
    }

    /** Lo stesso dispositivo valido con la nuova versione delle credenziali. */
    public DispositivoConnesso riallineato(long nuovaVersione) {
        return new DispositivoConnesso(id, accountId, impronta, improntaPrecedente, ruotatoIl, nuovaVersione, creatoIl,
                usatoIl, scadenza);
    }

    public boolean scaduto(Instant ora) {
        return !scadenza.isAfter(ora);
    }

    @Override
    public String toString() {
        return "DispositivoConnesso[id=" + id + ", accountId=" + accountId + ", scadenza=" + scadenza + "]";
    }
}
