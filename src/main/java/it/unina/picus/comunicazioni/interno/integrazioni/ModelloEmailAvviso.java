package it.unina.picus.comunicazioni.interno.integrazioni;

import org.springframework.web.util.HtmlUtils;

/**
 * Testo dell'avviso email di una nuova comunicazione del Banco, in testo semplice e in HTML. Contiene solo il saluto,
 * l'avviso e il link a PICUS: niente titolo, testo o allegati della comunicazione, che restano riservati ai
 * destinatari dentro PICUS. Il nome, scritto da una persona, viene reso sicuro per l'HTML.
 */
final class ModelloEmailAvviso {

    /** Oggetto e corpo dell'email nelle due versioni. */
    record Contenuto(String oggetto, String testo, String html) {}

    static final String OGGETTO = "PICUS | Nuova comunicazione del Banco";

    private static final String AVVISO = "Il Banco ti ha inviato una nuova comunicazione su PICUS.";
    private static final String ISTRUZIONI = "Accedi a PICUS per leggerla, scaricare gli eventuali allegati e "
            + "confermarne la ricezione.";
    private static final String CONFERMA = "La ricezione si conferma solo in PICUS, con il pulsante «Confermo la "
            + "ricezione»: questa email non la sostituisce.";
    private static final String PULSANTE = "Apri le comunicazioni";

    private ModelloEmailAvviso() {
    }

    /**
     * Avviso di una nuova comunicazione.
     *
     * @param nome nome del destinatario, se noto
     * @param link indirizzo della sezione Comunicazioni di PICUS
     * @return oggetto e corpo dell'email
     */
    static Contenuto nuovaComunicazione(String nome, String link) {
        boolean conNome = nome != null && !nome.isBlank();
        String salutoTesto = conNome ? "Gentile " + nome.strip() + "," : "Gentile Utente,";
        String salutoHtml = conNome ? "Gentile <strong>" + HtmlUtils.htmlEscape(nome.strip()) + "</strong>,"
                : "Gentile Utente,";
        return new Contenuto(OGGETTO, testo(salutoTesto, link), html(salutoHtml, HtmlUtils.htmlEscape(link)));
    }

    private static String testo(String saluto, String link) {
        return """
                %s

                %s
                %s

                %s
                %s

                %s

                Cordiali saluti,
                Team PICUS
                (Questa è un'email generata automaticamente, si prega di non rispondere a questo indirizzo.)
                """.formatted(saluto, AVVISO, ISTRUZIONI, PULSANTE + ":", link, CONFERMA);
    }

    private static String html(String saluto, String linkSicuro) {
        return """
                <!DOCTYPE html>
                <html lang="it">
                <head>
                    <meta charset="UTF-8">
                    <meta name="viewport" content="width=device-width, initial-scale=1.0">
                    <title>%1$s</title>
                </head>
                <body style="margin: 0; padding: 0; background-color: #f4f6f9; font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Helvetica, Arial, sans-serif; color: #1f2937;">
                    <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0" style="background-color: #f4f6f9; padding: 32px 16px;">
                        <tr>
                            <td align="center">
                                <table role="presentation" width="600" cellspacing="0" cellpadding="0" border="0" style="max-width: 600px; width: 100%%; background-color: #ffffff; border-radius: 8px; border: 1px solid #e5e7eb;">
                                    <tr>
                                        <td style="background-color: #1e3a8a; padding: 28px 32px;">
                                            <span style="font-size: 22px; font-weight: 700; color: #ffffff;">PICUS</span>
                                        </td>
                                    </tr>
                                    <tr>
                                        <td style="padding: 32px;">
                                            <h1 style="margin: 0 0 16px 0; font-size: 20px; font-weight: 600; color: #111827;">Nuova comunicazione del Banco</h1>
                                            <p style="margin: 0 0 16px 0; font-size: 15px; line-height: 1.6; color: #374151;">%2$s</p>
                                            <p style="margin: 0 0 24px 0; font-size: 15px; line-height: 1.6; color: #374151;">%3$s %4$s</p>
                                            <table role="presentation" cellspacing="0" cellpadding="0" border="0" style="margin: 0 auto 28px auto;">
                                                <tr>
                                                    <td align="center" style="border-radius: 6px; background-color: #2563eb;">
                                                        <a href="%5$s" target="_blank" style="display: inline-block; padding: 14px 28px; font-size: 15px; font-weight: 600; color: #ffffff; text-decoration: none; border-radius: 6px;">%6$s</a>
                                                    </td>
                                                </tr>
                                            </table>
                                            <p style="margin: 0 0 16px 0; font-size: 13px; line-height: 1.5; color: #6b7280;">%7$s</p>
                                            <p style="margin: 0; font-size: 12px; line-height: 1.5; color: #6b7280; word-break: break-all;">
                                                Se il pulsante non funziona, copia e incolla questo indirizzo nel browser:<br/>
                                                <a href="%5$s" style="color: #2563eb; text-decoration: underline;">%5$s</a>
                                            </p>
                                        </td>
                                    </tr>
                                    <tr>
                                        <td style="background-color: #f9fafb; padding: 20px 32px; border-top: 1px solid #e5e7eb; text-align: center; font-size: 12px; line-height: 1.5; color: #9ca3af;">
                                            Questa comunicazione è stata inviata automaticamente dal sistema <strong>PICUS</strong>. Si prega di non rispondere a questa email.
                                        </td>
                                    </tr>
                                </table>
                            </td>
                        </tr>
                    </table>
                </body>
                </html>
                """.formatted(HtmlUtils.htmlEscape(OGGETTO), saluto, HtmlUtils.htmlEscape(AVVISO),
                HtmlUtils.htmlEscape(ISTRUZIONI), linkSicuro, HtmlUtils.htmlEscape(PULSANTE),
                HtmlUtils.htmlEscape(CONFERMA));
    }
}
