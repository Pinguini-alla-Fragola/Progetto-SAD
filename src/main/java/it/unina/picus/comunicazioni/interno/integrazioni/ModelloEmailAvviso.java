package it.unina.picus.comunicazioni.interno.integrazioni;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

import it.unina.picus.comunicazioni.interno.dominio.GenereComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.MotivoAvvisoEmail;
import it.unina.picus.shared.ModelloEmailLink;
import it.unina.picus.shared.ModelloEmailLink.Contenuto;
import it.unina.picus.shared.ModelloEmailLink.Dato;
import it.unina.picus.shared.ModelloEmailLink.Introduzione;
import it.unina.picus.shared.ModelloEmailLink.Misurazione;
import it.unina.picus.shared.ModelloEmailLink.Testi;
import it.unina.picus.shared.OraDiRoma;

/**
 * Testi delle email che avvisano di una comunicazione o di un promemoria del Banco, al primo invio e nel sollecito a
 * chi non ha letto, con l'impaginazione comune delle email di PICUS. Riportano solo la data d'invio e il link alla
 * pagina in PICUS: niente titolo, testo o allegati, che restano riservati ai destinatari dentro PICUS.
 */
final class ModelloEmailAvviso {

    private static final DateTimeFormatter DATA_ORA =
            DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm", Locale.ITALIAN).withZone(OraDiRoma.FUSO);
    private static final DateTimeFormatter GIORNO =
            DateTimeFormatter.ofPattern("d MMMM", Locale.ITALIAN).withZone(OraDiRoma.FUSO);

    private static final List<String> NOTE =
            List.of("La lettura si conferma solo in PICUS, con «Confermo la lettura»: questa email non basta.");

    private ModelloEmailAvviso() {
    }

    /**
     * Email di avviso.
     *
     * @param genere comunicazione o promemoria
     * @param motivo primo invio o sollecito a chi non ha letto
     * @param inviataIl istante in cui il Banco l'ha inviata
     * @param link indirizzo della pagina della comunicazione
     * @return oggetto e corpo dell'email
     */
    static Contenuto per(GenereComunicazione genere, MotivoAvvisoEmail motivo, Instant inviataIl, String link) {
        Parti parti = parti(genere, motivo, inviataIl);
        return ModelloEmailLink.componi(parti.testi(), parti.introduzione(), parti.dati(), link);
    }

    /**
     * Email di avviso con la misurazione dell'apertura (#262): stessi testi, più l'immagine e la nota con il link alle
     * preferenze nella sola parte HTML.
     *
     * @param genere comunicazione o promemoria
     * @param motivo primo invio o sollecito a chi non ha letto
     * @param inviataIl istante in cui il Banco l'ha inviata
     * @param link indirizzo della pagina della comunicazione
     * @param misurazione indirizzi dell'immagine e delle preferenze
     * @return oggetto e corpo dell'email
     */
    static Contenuto misurata(GenereComunicazione genere, MotivoAvvisoEmail motivo, Instant inviataIl, String link,
            Misurazione misurazione) {
        Parti parti = parti(genere, motivo, inviataIl);
        return ModelloEmailLink.componiMisurata(parti.testi(), parti.introduzione(), parti.dati(), link, misurazione);
    }

    private record Parti(Testi testi, Introduzione introduzione, List<Dato> dati) {}

    private static Parti parti(GenereComunicazione genere, MotivoAvvisoEmail motivo, Instant inviataIl) {
        boolean promemoria = genere == GenereComunicazione.PROMEMORIA;
        Dato inviata = new Dato(promemoria ? "Inviato" : "Inviata", DATA_ORA.format(inviataIl));
        String pulsante = promemoria ? "Leggi il promemoria" : "Leggi la comunicazione";
        Testi testi;
        String frase;
        if (motivo == MotivoAvvisoEmail.SOLLECITO) {
            String giorno = GIORNO.format(inviataIl);
            testi = promemoria
                    ? new Testi("Da leggere: promemoria del Banco del " + giorno,
                            "Non hai ancora confermato di averlo letto.", "Hai un promemoria da leggere", pulsante, NOTE)
                    : new Testi("Da leggere: comunicazione del Banco del " + giorno,
                            "Non hai ancora confermato di averla letta.", "Hai una comunicazione da leggere", pulsante,
                            NOTE);
            frase = "Il Banco ti ricorda " + (promemoria ? "un promemoria" : "una comunicazione")
                    + " che non hai ancora confermato di aver letto.";
        } else {
            testi = promemoria
                    ? new Testi("Nuovo promemoria dal Banco", "Leggilo in PICUS e conferma di averlo letto.",
                            "Hai un nuovo promemoria", pulsante, NOTE)
                    : new Testi("Nuova comunicazione dal Banco", "Leggila in PICUS e conferma di averla letta.",
                            "Hai una nuova comunicazione", pulsante, NOTE);
            frase = promemoria
                    ? "Il Banco ti ha inviato un promemoria. Si legge solo in PICUS, dopo l’accesso."
                    : "Il Banco ti ha inviato una comunicazione. Il testo e gli allegati si leggono solo in PICUS, "
                            + "dopo l’accesso.";
        }
        return new Parti(testi, Introduzione.semplice(frase), List.of(inviata));
    }
}
