package it.unina.picus.shared;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.core.io.ClassPathResource;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.web.util.HtmlUtils;

import jakarta.mail.MessagingException;

/**
 * Impaginazione comune delle email di PICUS, che portano tutte un link all'applicazione. Da pochi elementi costruisce
 * l'oggetto e il corpo in due versioni: HTML (a tabelle, stili in linea, regole per il telefono e per il tema scuro,
 * logo allegato) e testo semplice, con le stesse frasi e senza il titolo, che ripete l'oggetto. Ciò che scrive una
 * persona, come un nome, e il link sono resi sicuri per l'HTML. Gli altri moduli compongono le loro email con
 * {@link #componi} e le scrivono nel messaggio con {@link #scrivi}.
 */
public final class ModelloEmailLink {

    /** Oggetto e corpo dell'email nelle due versioni. */
    public record Contenuto(String oggetto, String testo, String html) {}

    /**
     * Testi fissi di un'email, scritti dal sistema e non da una persona.
     *
     * @param oggetto oggetto dell'email
     * @param anteprima riga che i programmi di posta mostrano accanto all'oggetto, nascosta nel corpo
     * @param titolo titolo in testa al corpo HTML
     * @param testoPulsante testo del pulsante, ripreso nel testo semplice prima del link
     * @param note frasi sotto il pulsante
     */
    public record Testi(String oggetto, String anteprima, String titolo, String testoPulsante, List<String> note) {

        public Testi {
            note = List.copyOf(note);
        }
    }

    /**
     * Frase d'apertura, con una parte in evidenza (per esempio il nome dell'organizzazione) che può essere vuota.
     *
     * @param prima testo prima della parte in evidenza
     * @param evidenziato parte in grassetto, scritta da una persona; vuota se non c'è
     * @param dopo testo dopo la parte in evidenza
     */
    public record Introduzione(String prima, String evidenziato, String dopo) {

        public Introduzione {
            prima = prima == null ? "" : prima;
            evidenziato = evidenziato == null ? "" : evidenziato;
            dopo = dopo == null ? "" : dopo;
        }

        /** Frase senza parte in evidenza. */
        public static Introduzione semplice(String frase) {
            return new Introduzione(frase, "", "");
        }

        String inTesto() {
            return prima + evidenziato + dopo;
        }
    }

    /**
     * Dato mostrato in un riquadro sopra il pulsante, come l'email dell'account o la data d'invio.
     *
     * @param etichetta nome del dato
     * @param valore valore, anche scritto da una persona
     */
    public record Dato(String etichetta, String valore) {}

    /**
     * Misurazione dell'apertura di un'email (#262), solo nella versione HTML: un'immagine trasparente di un pixel, che
     * il programma di posta chiede quando mostra le immagini, e una nota con il link alle preferenze dove escludersi
     * dalla misurazione. Il testo semplice resta senza.
     *
     * @param immagine indirizzo completo dell'immagine, con il codice casuale della campagna, uguale per tutti
     * @param preferenze indirizzo completo delle preferenze dell'account
     */
    public record Misurazione(String immagine, String preferenze) {

        public Misurazione {
            Objects.requireNonNull(immagine, "immagine");
            Objects.requireNonNull(preferenze, "preferenze");
        }
    }

    /** Content-ID del logo allegato, richiamato dall'HTML con {@code cid:picus-logo}. */
    static final String CONTENT_ID_LOGO = "picus-logo";

    private static final ClassPathResource LOGO = new ClassPathResource("email/picus-logo.png");

    private static final String PIEDE = "Email automatica di PICUS. Le risposte a questo indirizzo non vengono lette.";

    private static final String FONT =
            "font-family:'Segoe UI', -apple-system, BlinkMacSystemFont, Roboto, Helvetica, Arial, sans-serif;";

    /** Stili in linea del tema chiaro su computer, per classe; il blocco {@code <style>} li adatta. */
    private static final Map<String, String> STILI = Map.ofEntries(
            Map.entry("corpo", "margin:0;padding:0;background-color:#f5f3ed;"),
            Map.entry("esterno", "background-color:#f5f3ed;"),
            Map.entry("cella-esterna", "padding:36px 16px 12px;"),
            Map.entry("carta", "width:100%;max-width:600px;background-color:#ffffff;border:1px solid #d5ddda;"
                    + "border-radius:14px;"),
            Map.entry("testata", "padding:30px 40px 0 40px;"),
            Map.entry("marchio", FONT + "font-size:17px;font-weight:700;letter-spacing:.06em;color:#192c3a;"
                    + "padding-left:10px;"),
            Map.entry("contenuto", "padding:26px 40px 36px 40px;"),
            Map.entry("titolo", "margin:0 0 12px 0;font-family:Georgia, 'Times New Roman', serif;font-size:28px;"
                    + "line-height:1.2;font-weight:400;letter-spacing:-.01em;color:#253f4c;"),
            Map.entry("paragrafo", "margin:0 0 20px 0;" + FONT + "font-size:16px;line-height:1.6;color:#3a545e;"),
            Map.entry("forte", "color:#192c3a;font-weight:600;"),
            Map.entry("dato", "padding:12px 16px;background-color:#e6eef0;border-radius:8px;" + FONT),
            Map.entry("dato-etichetta", "display:block;font-size:13px;line-height:1.4;color:#536971;"),
            Map.entry("dato-valore", "display:block;font-size:16px;line-height:1.45;font-weight:600;color:#192c3a;"
                    + "word-break:break-word;"),
            Map.entry("pulsante-tab", "margin:4px 0 0 0;"),
            Map.entry("pulsante-td", "border-radius:8px;background-color:#253f4c;"),
            Map.entry("pulsante", "display:inline-block;padding:14px 24px;" + FONT + "font-size:16px;line-height:1.25;"
                    + "font-weight:700;color:#ffffff;text-decoration:none;border-radius:8px;"),
            Map.entry("note", "padding-top:24px;margin-top:28px;border-top:1px solid #d5ddda;"),
            Map.entry("nota", "margin:0 0 10px 0;" + FONT + "font-size:14px;line-height:1.55;color:#536971;"),
            Map.entry("riserva", "margin:14px 0 0 0;" + FONT + "font-size:13px;line-height:1.5;color:#536971;"
                    + "word-break:break-all;"),
            Map.entry("link", "color:#116782;text-decoration:underline;"),
            Map.entry("piede", "padding:18px 40px 36px;" + FONT + "font-size:13px;line-height:1.5;color:#536971;"));

    /*
    Regole applicate sopra gli stili in linea dai programmi che le leggono: larghezza del telefono e tema scuro (Apple
    Mail, iOS, Outlook per Mac, Samsung, Thunderbird). Gmail non le legge e scurisce l'email da sé.
    */
    private static final String REGOLE = """
            <style>
              :root { color-scheme: light dark; supported-color-schemes: light dark; }
              @media only screen and (max-width: 480px) {
                .cella-esterna { padding:12px 10px 8px !important; }
                .testata { padding:22px 22px 0 22px !important; }
                .contenuto { padding:20px 22px 26px 22px !important; }
                .titolo { font-size:25px !important; }
                .pulsante-tab { width:100% !important; }
                .pulsante { display:block !important; text-align:center !important; }
                .piede { padding:14px 22px 24px !important; }
              }
              @media (prefers-color-scheme: dark) {
                .corpo, .esterno { background-color:#0d181f !important; }
                .carta { background-color:#172a34 !important; border-color:#2e4855 !important; }
                .marchio, .forte, .dato-valore { color:#e6eef0 !important; }
                .titolo { color:#8ccbe0 !important; }
                .paragrafo { color:#c4d2d6 !important; }
                .dato { background-color:#203a46 !important; }
                .dato-etichetta, .nota, .riserva, .piede { color:#a5b8be !important; }
                .pulsante-td { background-color:#8ccbe0 !important; }
                .pulsante { color:#172a34 !important; }
                .note { border-color:#2e4855 !important; }
                .link { color:#7cc8e3 !important; }
              }
            </style>""";

    /*
    Struttura dell'email. {{.classe}} diventa class e style della classe; {{nome}} un valore già reso sicuro. I
    segnaposto si riempiono in un solo passaggio, così un valore che contiene "{{...}}" resta testo.
    */
    private static final String STRUTTURA = """
            <!DOCTYPE html>
            <html lang="it">
            <head>
            <meta charset="UTF-8">
            <meta name="viewport" content="width=device-width, initial-scale=1.0">
            <meta name="color-scheme" content="light dark">
            <meta name="supported-color-schemes" content="light dark">
            <title>{{oggetto}}</title>
            {{regole}}
            </head>
            <body{{.corpo}}>
            <div style="display:none;max-height:0;overflow:hidden;mso-hide:all;font-size:1px;line-height:1px;\
            color:transparent;">{{anteprima}}&#8199;&#65279;&#847;&#8199;&#65279;&#847;&#8199;&#65279;&#847;</div>
            <table role="presentation" width="100%" cellspacing="0" cellpadding="0" border="0"{{.esterno}}>
            <tr><td align="center"{{.cella-esterna}}>
            <table role="presentation" width="600" cellspacing="0" cellpadding="0" border="0"{{.carta}}>
            <tr><td{{.testata}}>
            <table role="presentation" cellspacing="0" cellpadding="0" border="0"><tr>
            <td style="width:32px;height:32px;"><img src="cid:picus-logo" width="32" height="32" alt="" \
            style="display:block;width:32px;height:32px;border:0;border-radius:8px;"></td>
            <td{{.marchio}}>PICUS</td>
            </tr></table>
            </td></tr>
            <tr><td{{.contenuto}}>
            <h1{{.titolo}}>{{titolo}}</h1>
            <p{{.paragrafo}}>{{introduzione}}</p>
            {{dati}}<table role="presentation" cellspacing="0" cellpadding="0" border="0"{{.pulsante-tab}}><tr>
            <td{{.pulsante-td}}><a href="{{link}}" target="_blank"{{.pulsante}}>{{pulsante}}</a></td>
            </tr></table>
            <div{{.note}}>
            {{note}}{{misurazione}}<p{{.riserva}}>Se il pulsante non si apre, copia questo indirizzo nel browser:<br>\
            <a href="{{link}}"{{.link}}>{{link}}</a></p>
            </div>
            </td></tr>
            </table>
            </td></tr>
            <tr><td align="center"{{.piede}}>{{piede}}</td></tr>
            </table>
            {{immagine}}</body>
            </html>
            """;

    private static final String TABELLA_DATI = """
            <table role="presentation" width="100%" cellspacing="0" cellpadding="0" border="0" \
            style="margin:0 0 16px 0;">{{righe}}</table>
            """;

    private static final String RIGA_DATO = "<tr><td{{.dato}}><span{{.dato-etichetta}}>{{etichetta}}</span>"
            + "<span{{.dato-valore}}>{{valore}}</span></td></tr>"
            + "<tr><td style=\"height:8px;line-height:8px;font-size:0;\">&nbsp;</td></tr>";

    private static final String NOTA = "<p{{.nota}}>{{nota}}</p>\n";

    private static final String NOTA_MISURAZIONE = "<p{{.nota}}>Questa email contiene un’immagine invisibile, uguale "
            + "per tutti i destinatari, che conta in forma anonima quante volte le email di questo invio vengono "
            + "aperte. Puoi escluderti dalle <a href=\"{{preferenze}}\"{{.link}}>preferenze del tuo account</a>.</p>\n";

    private static final String IMMAGINE_MISURAZIONE = "<img src=\"{{immagine}}\" width=\"1\" height=\"1\" alt=\"\" "
            + "style=\"display:block;width:1px;height:1px;border:0;\">\n";

    private static final Pattern SEGNAPOSTO = Pattern.compile("\\{\\{(\\.?[a-z-]+)}}");

    private ModelloEmailLink() {
    }

    /**
     * Compone un'email: titolo, frase d'apertura, dati, pulsante verso il link e note.
     *
     * @param testi testi fissi dell'email
     * @param introduzione frase d'apertura
     * @param dati dati mostrati sopra il pulsante, anche nessuno
     * @param link indirizzo completo del link
     * @return oggetto e corpo dell'email
     */
    public static Contenuto componi(Testi testi, Introduzione introduzione, List<Dato> dati, String link) {
        return new Contenuto(testi.oggetto(), testo(testi, introduzione, dati, link),
                html(testi, introduzione, dati, link, null));
    }

    /**
     * Compone un'email come {@link #componi}, con la misurazione dell'apertura nella sola versione HTML: immagine in
     * fondo e nota con il link alle preferenze sotto il pulsante.
     *
     * @param testi testi fissi dell'email
     * @param introduzione frase d'apertura
     * @param dati dati mostrati sopra il pulsante, anche nessuno
     * @param link indirizzo completo del link
     * @param misurazione immagine e preferenze, solo per chi non si è escluso dalla misurazione
     * @return oggetto e corpo dell'email
     */
    public static Contenuto componiMisurata(Testi testi, Introduzione introduzione, List<Dato> dati, String link,
            Misurazione misurazione) {
        return new Contenuto(testi.oggetto(), testo(testi, introduzione, dati, link),
                html(testi, introduzione, dati, link, Objects.requireNonNull(misurazione, "misurazione")));
    }

    /**
     * Scrive oggetto, testo, HTML e logo nel messaggio. Il messaggio deve essere multipart; mittente e destinatario
     * restano a chi spedisce.
     *
     * @param helper messaggio da riempire, creato in modalità multipart
     * @param contenuto email composta con {@link #componi}
     * @throws MessagingException se il messaggio non accetta le parti
     */
    public static void scrivi(MimeMessageHelper helper, Contenuto contenuto) throws MessagingException {
        helper.setSubject(contenuto.oggetto());
        helper.setText(contenuto.testo(), contenuto.html());
        // dopo setText, perché i programmi di posta trovino il logo richiamato dall'HTML
        helper.addInline(CONTENT_ID_LOGO, "picus-logo.png", LOGO, "image/png");
    }

    /**
     * Scrive una durata in ore se sono intere, in minuti se sono interi, altrimenti in secondi: «72 ore», «1 ora»,
     * «90 minuti», «45 secondi»; sotto il secondo, che la proprietà {@code Duration} ammette, «meno di un secondo».
     *
     * @param durata durata da scrivere
     * @return la durata in parole
     */
    public static String inParole(Duration durata) {
        if (durata.toSeconds() < 1) {
            return "meno di un secondo";
        }
        if (durata.toSecondsPart() != 0) {
            long secondi = durata.toSeconds();
            return secondi + (secondi == 1 ? " secondo" : " secondi");
        }
        if (durata.toMinutesPart() == 0 && durata.toHours() > 0) {
            long ore = durata.toHours();
            return ore + (ore == 1 ? " ora" : " ore");
        }
        long minuti = durata.toMinutes();
        return minuti + (minuti == 1 ? " minuto" : " minuti");
    }

    private static String testo(Testi testi, Introduzione introduzione, List<Dato> dati, String link) {
        StringBuilder testo = new StringBuilder()
                .append(introduzione.inTesto()).append("\n\n")
                .append(testi.testoPulsante()).append(":\n")
                .append(link).append("\n\n");
        if (!dati.isEmpty()) {
            dati.forEach(dato -> testo.append(dato.etichetta()).append(": ").append(dato.valore()).append('\n'));
            testo.append('\n');
        }
        testi.note().forEach(nota -> testo.append(nota).append('\n'));
        return testo.append("\n--\n").append(PIEDE).append('\n').toString();
    }

    /** La misurazione è {@code null} nelle email senza immagine. */
    private static String html(Testi testi, Introduzione introduzione, List<Dato> dati, String link,
            Misurazione misurazione) {
        StringBuilder righe = new StringBuilder();
        dati.forEach(dato -> righe.append(riempi(RIGA_DATO,
                Map.of("etichetta", sicuro(dato.etichetta()), "valore", sicuro(dato.valore())))));
        StringBuilder note = new StringBuilder();
        testi.note().forEach(nota -> note.append(riempi(NOTA, Map.of("nota", sicuro(nota)))));
        return riempi(STRUTTURA, Map.ofEntries(
                Map.entry("oggetto", sicuro(testi.oggetto())),
                Map.entry("regole", REGOLE),
                Map.entry("anteprima", sicuro(testi.anteprima())),
                Map.entry("titolo", sicuro(testi.titolo())),
                Map.entry("introduzione", introduzioneHtml(introduzione)),
                Map.entry("dati", dati.isEmpty() ? "" : riempi(TABELLA_DATI, Map.of("righe", righe.toString()))),
                Map.entry("link", sicuro(link)),
                Map.entry("pulsante", sicuro(testi.testoPulsante())),
                Map.entry("note", note.toString()),
                Map.entry("misurazione", misurazione == null ? ""
                        : riempi(NOTA_MISURAZIONE, Map.of("preferenze", sicuro(misurazione.preferenze())))),
                Map.entry("piede", sicuro(PIEDE)),
                Map.entry("immagine", misurazione == null ? ""
                        : riempi(IMMAGINE_MISURAZIONE, Map.of("immagine", sicuro(misurazione.immagine()))))));
    }

    private static String introduzioneHtml(Introduzione introduzione) {
        String evidenza = introduzione.evidenziato().isEmpty() ? ""
                : riempi("<strong{{.forte}}>{{nome}}</strong>", Map.of("nome", sicuro(introduzione.evidenziato())));
        return sicuro(introduzione.prima()) + evidenza + sicuro(introduzione.dopo());
    }

    /** Riempie i segnaposto in un solo passaggio: i valori inseriti non vengono riletti. */
    private static String riempi(String modello, Map<String, String> valori) {
        return SEGNAPOSTO.matcher(modello).replaceAll(segnaposto -> {
            String chiave = segnaposto.group(1);
            String valore = chiave.startsWith(".") ? attributi(chiave.substring(1)) : valori.get(chiave);
            if (valore == null) {
                throw new IllegalStateException("Segnaposto senza valore: " + chiave);
            }
            return Matcher.quoteReplacement(valore);
        });
    }

    private static String attributi(String classe) {
        String stile = STILI.get(classe);
        return stile == null ? null : " class=\"" + classe + "\" style=\"" + stile + "\"";
    }

    /** Solo i caratteri speciali dell'HTML: le lettere accentate restano com'è, il documento è UTF-8. */
    private static String sicuro(String valore) {
        return HtmlUtils.htmlEscape(valore, "UTF-8");
    }
}
