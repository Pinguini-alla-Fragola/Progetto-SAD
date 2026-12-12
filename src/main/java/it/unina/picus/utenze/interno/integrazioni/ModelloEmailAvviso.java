package it.unina.picus.utenze.interno.integrazioni;

import java.util.List;

import it.unina.picus.shared.ModelloEmailLink;
import it.unina.picus.shared.ModelloEmailLink.Contenuto;
import it.unina.picus.shared.ModelloEmailLink.Dato;
import it.unina.picus.shared.ModelloEmailLink.Introduzione;
import it.unina.picus.shared.ModelloEmailLink.Testi;
import it.unina.picus.utenze.interno.applicazione.AvvisoSicurezza;

/**
 * Testi delle email di avviso dopo un cambio delle credenziali. Il pulsante porta solo alla pagina di accesso: nessun
 * token e nessuna azione da confermare, così l'avviso non si presta a imitazioni che chiedono un clic.
 */
final class ModelloEmailAvviso {

    private static final String PULSANTE = "Apri PICUS";
    private static final String NON_SEI_TU = "Non l’hai fatto tu? Dalla pagina di accesso scegli «Password "
            + "dimenticata?» e imposta una nuova password: le sessioni aperte si chiudono e le passkey si rimuovono.";

    private ModelloEmailAvviso() {
    }

    /**
     * @param avviso cambio avvenuto
     * @param email indirizzo dell'account a cui va l'avviso
     * @param linkAccesso indirizzo della pagina di accesso
     */
    static Contenuto di(AvvisoSicurezza avviso, String email, String linkAccesso) {
        Testi testi = switch (avviso) {
            case PASSKEY_AGGIUNTA -> testi("Nuova passkey sul tuo account PICUS", "Nuova passkey aggiunta",
                    "Sul tuo account PICUS è stata aggiunta una passkey.", NON_SEI_TU);
            case PASSKEY_RIMOSSA -> testi("Passkey rimossa dal tuo account PICUS", "Passkey rimossa",
                    "Dal tuo account PICUS è stata rimossa una passkey.", NON_SEI_TU);
            case PASSWORD_REIMPOSTATA -> testi("Password di PICUS cambiata", "Password cambiata",
                    "La password del tuo account PICUS è stata cambiata con il link di recupero e le passkey sono "
                            + "state rimosse.", NON_SEI_TU);
            case EMAIL_CAMBIATA -> testi("Email di accesso a PICUS cambiata", "Email di accesso cambiata",
                    "Il Banco ha cambiato l’email di accesso del tuo account PICUS: questo indirizzo non serve più "
                            + "per entrare.", "Non te lo aspettavi? Contatta il Banco.");
        };
        return ModelloEmailLink.componi(testi, Introduzione.semplice(testi.anteprima()),
                List.of(new Dato("Email dell’account", email)), linkAccesso);
    }

    private static Testi testi(String oggetto, String titolo, String frase, String nota) {
        return new Testi(oggetto, frase, titolo, PULSANTE, List.of(nota));
    }
}
