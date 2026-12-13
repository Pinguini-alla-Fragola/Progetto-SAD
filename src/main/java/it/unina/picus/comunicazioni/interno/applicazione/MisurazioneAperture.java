package it.unina.picus.comunicazioni.interno.applicazione;

import java.util.List;

import it.unina.picus.comunicazioni.interno.dominio.ImpostazioneMisurazione;
import it.unina.picus.comunicazioni.interno.dominio.RiepilogoAperture;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Caso d'uso del Banco: accende o spegne per tutti la misurazione delle aperture delle email (#262), accesa finché il
 * Banco non la spegne, e ne consulta il riepilogo per mese d'invio e genere, aggiornato a ogni lettura.
 */
public interface MisurazioneAperture {

    /**
     * Legge l'interruttore.
     *
     * @param attore identità verificata della sessione
     * @return l'interruttore con la sua revisione
     * @throws SecurityException se l'attore non è il Banco
     */
    StatoMisurazione impostazione(IdentitaAutenticata attore);

    /**
     * Accende o spegne la misurazione partendo dalla revisione letta. Spegnerla rende subito inutilizzabili le immagini
     * delle email già spedite, anche se poi si riaccende; i conteggi già fatti restano.
     *
     * @param attore identità verificata della sessione
     * @param attiva nuovo valore
     * @param versioneRecord revisione letta dal Banco
     * @return l'interruttore aggiornato
     * @throws SecurityException se l'attore non è il Banco
     * @throws ImpostazioneModificataException se un altro utente l'ha cambiato dopo la lettura
     */
    StatoMisurazione aggiorna(IdentitaAutenticata attore, boolean attiva, long versioneRecord);

    /**
     * Riepilogo dei gruppi conservati, dal mese più recente. I numeri vengono solo dalle campagne con almeno
     * {@value it.unina.picus.comunicazioni.interno.dominio.RegoleAperture#SOGLIA_EMAIL} email misurate.
     *
     * @param attore identità verificata della sessione
     * @return l'interruttore e un riepilogo per mese e genere con almeno un invio misurato
     * @throws SecurityException se l'attore non è il Banco
     */
    RiepilogoMisurazione riepilogo(IdentitaAutenticata attore);

    /**
     * Interruttore per le impostazioni del Banco.
     *
     * @param impostazione valore e revisione
     * @param testiDiProva vero se Termini e informativa sono ancora versioni di prova: la misurazione serve solo al
     *                     collaudo
     */
    record StatoMisurazione(ImpostazioneMisurazione impostazione, boolean testiDiProva) {}

    /**
     * Riepilogo per il Banco.
     *
     * @param misurazioneAttiva vero se le email si misurano adesso
     * @param gruppi riepilogo dei gruppi conservati, dal mese più recente
     */
    record RiepilogoMisurazione(boolean misurazioneAttiva, List<RiepilogoAperture> gruppi) {

        public RiepilogoMisurazione {
            gruppi = List.copyOf(gruppi);
        }
    }
}
