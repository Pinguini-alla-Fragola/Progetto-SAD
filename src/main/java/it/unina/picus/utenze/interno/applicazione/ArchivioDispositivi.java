package it.unina.picus.utenze.interno.applicazione;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Dove si conservano i dispositivi connessi (#532). Ogni metodo partecipa alla transazione di chi lo chiama. */
public interface ArchivioDispositivi {

    void registra(DispositivoConnesso dispositivo);

    /**
     * Legge il dispositivo con il lock della riga: due ripristini concorrenti dello stesso cookie si alternano.
     *
     * @param id identificativo letto dal cookie
     * @return il dispositivo, se esiste
     */
    Optional<DispositivoConnesso> bloccaPerAggiornare(UUID id);

    /** Salva segreto, versione e scadenza di un dispositivo letto con {@link #bloccaPerAggiornare}. */
    void aggiorna(DispositivoConnesso dispositivo);

    void dimentica(DispositivoConnesso dispositivo);

    /** Dimentica il dispositivo con questo identificativo, se esiste ancora. */
    void dimentica(UUID id);

    /** @return vero se il dispositivo esiste ed è dell'account indicato */
    boolean esiste(UUID id, UUID accountId);

    void dimenticaTuttiDellAccount(UUID accountId);

    /** Dimentica i dispositivi dell'account scaduti o con una versione delle credenziali diversa da quella data. */
    void dimenticaNonPiuValidi(UUID accountId, long versioneCredenziali, Instant ora);

    /** @return quanti dispositivi scaduti sono stati dimenticati, di tutti gli account */
    int dimenticaScaduti(Instant ora);
}
