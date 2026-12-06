package it.unina.picus.utenze.interno.dominio;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

/**
 * Dove si registrano gli Operatori. Il dominio la usa senza sapere come vengono salvati i dati
 * (vedi l'adattatore in {@code interno.persistenza}).
 */
public interface RegistroOperatori {

    /** Controlla gli account di qualsiasi stato, anche revocati. */
    DisponibilitaEmail disponibilitaEmail(String email);

    boolean codiceFiscaleInUso(String codiceFiscale);

    /**
     * Salva account, profilo e misure, tutti insieme.
     *
     * @param dati i dati già controllati
     * @param hashPassword password già codificata, da salvare così com'è
     * @throws RegistrazioneInConflittoException se email o codice fiscale risultano già usati
     */
    OperatoreRegistrato registra(DatiOperatore dati, String hashPassword);

    /** Dati anagrafici salvati di un Operatore; nascita e codice fiscale mancano nei profili precedenti. */
    Optional<ProfiloAnagrafico> profiloAnagrafico(UUID operatoreId);

    /** Salva data e luogo di nascita già verificati nel profilo dell'Operatore. */
    void salvaNascita(UUID operatoreId, LocalDate dataNascita, String luogoNascitaCodice);

    record ProfiloAnagrafico(String codiceFiscale, LocalDate dataNascita, String luogoNascitaCodice) {}

    record OperatoreRegistrato(UUID id, String nomeVisualizzato, String email) {}
}
