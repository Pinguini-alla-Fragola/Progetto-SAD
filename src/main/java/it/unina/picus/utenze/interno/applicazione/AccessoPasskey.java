package it.unina.picus.utenze.interno.applicazione;

import it.unina.picus.utenze.interno.applicazione.AutenticazioneUtenze.AccessoVerificato;

/** Accesso a PICUS con una passkey, senza email né password. */
public interface AccessoPasskey {

    /**
     * Avvia un accesso con credenziale rilevabile: il dispositivo propone le passkey di PICUS che possiede.
     *
     * @return sfida da conservare nella sessione; al browser vanno le sue opzioni
     */
    SfidaPasskey avviaAccesso();

    /**
     * Conclude l'accesso con la risposta del dispositivo. Il chiamante apre la sessione solo con l'esito.
     *
     * @param sfida sfida conservata nella sessione, se presente
     * @param risposta risposta del browser, in JSON
     * @return accesso verificato, con ruolo e versione delle credenziali dell'account
     * @throws PasskeyException con motivo {@code ACCESSO_NON_RIUSCITO} per qualunque causa: sfida assente o
     *         scaduta, passkey non valida o sconosciuta, account non attivo
     */
    AccessoVerificato concludiAccesso(SfidaPasskey sfida, String risposta);
}
