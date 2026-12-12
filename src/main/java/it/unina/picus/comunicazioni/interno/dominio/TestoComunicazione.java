package it.unina.picus.comunicazioni.interno.dominio;

import java.net.IDN;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.commonmark.Extension;
import org.commonmark.ext.autolink.AutolinkExtension;
import org.commonmark.ext.task.list.items.TaskListItemsExtension;
import org.commonmark.node.AbstractVisitor;
import org.commonmark.node.Block;
import org.commonmark.node.Code;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.HardLineBreak;
import org.commonmark.node.Heading;
import org.commonmark.node.HtmlBlock;
import org.commonmark.node.HtmlInline;
import org.commonmark.node.Image;
import org.commonmark.node.IndentedCodeBlock;
import org.commonmark.node.Link;
import org.commonmark.node.LinkReferenceDefinition;
import org.commonmark.node.Node;
import org.commonmark.node.Paragraph;
import org.commonmark.node.SoftLineBreak;
import org.commonmark.node.SourceSpan;
import org.commonmark.node.Text;
import org.commonmark.parser.IncludeSourceSpans;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.commonmark.renderer.html.UrlSanitizer;

/**
 * Testo delle comunicazioni, come lo leggono Banco e destinatari. Il {@link FormatoTesto formato} registrato all'invio
 * dice come leggerlo, senza dedurlo dal testo.
 *
 * <p>Il testo semplice (le comunicazioni scritte prima della barra e i promemoria) si legge come allora: paragrafi
 * separati dalle righe vuote, a capo e segni come «1.» o «[…]:» così come sono scritti.
 *
 * <p>Il Markdown della barra di formattazione diventa HTML prodotto qui, mai quello scritto nel testo: tag e blocchi
 * HTML restano testo, un'immagine diventa un collegamento e restano solo i collegamenti {@code http}, {@code https} e
 * {@code mailto}, che si aprono in un'altra scheda. I titoli scendono di un livello, sotto l'oggetto della pagina. Un
 * a capo singolo resta un a capo. Niente sparisce in silenzio: una definizione di riferimento come
 * «[Turno]: 15:00» resta testo e un collegamento senza testo mostra il suo indirizzo.
 */
public final class TestoComunicazione {

    /** Profondità massima di citazioni ed elenchi annidati: oltre, i segni restano testo e la pagina non si allunga. */
    private static final int MASSIMO_BLOCCHI_APERTI = 24;
    private static final int MASSIMO_ANNIDAMENTO_IN_RIGA = 16;
    private static final List<String> SCHEMI_WEB = List.of("http://", "https://");
    private static final String POSTA = "mailto:";
    /** Dove finisce host e porta di un indirizzo web: al percorso, alla query o al frammento. */
    private static final String FINE_HOST = "/?#\\";
    private static final int PORTA_MASSIMA = 65_535;
    private static final int LUNGHEZZA_MASSIMA_NOME = 253;
    /** Una riga vuota, anche con spazi, divide i paragrafi del testo semplice. */
    private static final Pattern PARAGRAFI = Pattern.compile("\\R\\h*+\\R");
    private static final Pattern SPAZI = Pattern.compile("\\s+");
    private static final List<Extension> ESTENSIONI = List.of(TaskListItemsExtension.create(),
            AutolinkExtension.create());
    private static final Parser LETTORE = Parser.builder().extensions(ESTENSIONI)
            .includeSourceSpans(IncludeSourceSpans.BLOCKS)
            .maxOpenBlockParsers(MASSIMO_BLOCCHI_APERTI).maxInlineNesting(MASSIMO_ANNIDAMENTO_IN_RIGA).build();
    private static final HtmlRenderer HTML = HtmlRenderer.builder().extensions(ESTENSIONI)
            .escapeHtml(true)
            .sanitizeUrls(true)
            .urlSanitizer(new SoloIndirizziAmmessi())
            .softbreak("<br>\n")
            .attributeProviderFactory(contesto -> TestoComunicazione::attributi)
            .build();

    private TestoComunicazione() {
    }

    /**
     * Il testo pronto per la pagina.
     *
     * @param html HTML da mostrare; vuoto se il testo manca
     * @param collegamentiNonValidi testo dei collegamenti tolti perché l'indirizzo non è ammesso, per esempio «url»
     *         lasciato dalla barra, un indirizzo senza {@code https://} o senza un host valido: restano testo semplice
     */
    public record Resa(String html, List<String> collegamentiNonValidi) {

        public Resa {
            collegamentiNonValidi = List.copyOf(collegamentiNonValidi);
        }
    }

    /** {@return il testo come HTML da mostrare nel formato in cui è stato scritto; vuoto se il testo manca} */
    public static String html(String testo, FormatoTesto formato) {
        return formato == FormatoTesto.MARKDOWN ? rendi(testo).html() : paragrafi(testo);
    }

    /** {@return il testo Markdown come HTML da mostrare, con i collegamenti che non hanno un indirizzo ammesso} */
    public static Resa rendi(String testo) {
        if (testo == null || testo.isBlank()) {
            return new Resa("", List.of());
        }
        Node documento = LETTORE.parse(testo);
        AdattaPerLaPagina adatta = new AdattaPerLaPagina(testo);
        documento.accept(adatta);
        return new Resa(HTML.render(documento), adatta.collegamentiNonValidi);
    }

    /**
     * {@return il testo su una riga sola, per gli elenchi}: il testo semplice com'è, il Markdown senza i segni della
     * formattazione («**Entro** il [modulo](https://…)» diventa «Entro il modulo»).
     */
    public static String anteprima(String testo, FormatoTesto formato) {
        if (testo == null || testo.isBlank()) {
            return "";
        }
        if (formato != FormatoTesto.MARKDOWN) {
            return SPAZI.matcher(testo).replaceAll(" ").strip();
        }
        Node documento = LETTORE.parse(testo);
        documento.accept(new AdattaPerLaPagina(testo));
        SoloTesto visitatore = new SoloTesto();
        documento.accept(visitatore);
        return visitatore.testo();
    }

    /**
     * {@return vero se il testo Markdown, una volta formattato, mostra qualcosa da leggere}: falso per un testo fatto
     * solo di linee orizzontali, elenchi o titoli vuoti, spazi come {@code &nbsp;} o caratteri invisibili.
     */
    public static boolean leggibile(String testo) {
        return anteprima(testo, FormatoTesto.MARKDOWN).codePoints().anyMatch(TestoComunicazione::visibile);
    }

    /**
     * {@return vero per gli indirizzi che il testo può collegare}: {@code mailto} con qualcosa dopo i due punti,
     * {@code http} e {@code https} con un host valido (un nome, un indirizzo IPv4 o un IPv6 fra parentesi quadre) e,
     * se c'è, una porta da 1 a 65535. «https://:443» o «https://picus.test:abc» restano testo.
     */
    public static boolean indirizzoAmmesso(String indirizzo) {
        String ripulito = indirizzo == null ? "" : indirizzo.strip();
        if (iniziaCon(ripulito, POSTA)) {
            return ripulito.length() > POSTA.length();
        }
        return SCHEMI_WEB.stream().filter(schema -> iniziaCon(ripulito, schema)).findFirst()
                .map(schema -> hostEPortaValidi(ripulito.substring(schema.length())))
                .orElse(false);
    }

    private static boolean iniziaCon(String testo, String prefisso) {
        return testo.regionMatches(true, 0, prefisso, 0, prefisso.length());
    }

    /** Host e porta dopo {@code http://} o {@code https://}; un eventuale «utente@» davanti all'host non conta. */
    private static boolean hostEPortaValidi(String resto) {
        int fine = 0;
        while (fine < resto.length() && FINE_HOST.indexOf(resto.charAt(fine)) < 0) {
            fine++;
        }
        String autorita = resto.substring(0, fine);
        String hostEPorta = autorita.substring(autorita.lastIndexOf('@') + 1);
        if (hostEPorta.startsWith("[")) {
            int chiusa = hostEPorta.indexOf(']');
            return chiusa > 0 && letterale(hostEPorta.substring(1, chiusa), Inet6Address::ofLiteral)
                    && portaFacoltativa(hostEPorta.substring(chiusa + 1));
        }
        int duePunti = hostEPorta.indexOf(':');
        return duePunti < 0 ? nomeValido(hostEPorta)
                : nomeValido(hostEPorta.substring(0, duePunti)) && portaFacoltativa(hostEPorta.substring(duePunti));
    }

    /**
     * {@return vero per un nome di host valido}: etichette di lettere, cifre e trattini (anche accentate, come
     * «bücher.de»), e un indirizzo IPv4 valido quando l'ultima etichetta è un numero.
     */
    private static boolean nomeValido(String host) {
        String ascii;
        try {
            ascii = IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES);
        } catch (IllegalArgumentException e) {
            return false;
        }
        String nome = ascii.endsWith(".") ? ascii.substring(0, ascii.length() - 1) : ascii;
        if (nome.isEmpty() || nome.length() > LUNGHEZZA_MASSIMA_NOME) {
            return false;
        }
        return !soloCifre(nome.substring(nome.lastIndexOf('.') + 1)) || letterale(nome, Inet4Address::ofLiteral);
    }

    /** {@return vero se il lettore riconosce l'indirizzo IP scritto}, senza interrogare la rete. */
    private static boolean letterale(String indirizzo, Function<String, ?> lettore) {
        try {
            lettore.apply(indirizzo);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** {@return vero se dopo l'host non c'è niente, solo «:» o «:» con una porta da 1 a 65535} */
    private static boolean portaFacoltativa(String dopoHost) {
        if (dopoHost.isEmpty() || ":".equals(dopoHost)) {
            return true;
        }
        String cifre = dopoHost.substring(1);
        if (dopoHost.charAt(0) != ':' || cifre.length() > 5 || !soloCifre(cifre)) {
            return false;
        }
        int porta = Integer.parseInt(cifre);
        return porta >= 1 && porta <= PORTA_MASSIMA;
    }

    private static boolean soloCifre(String testo) {
        return testo.chars().allMatch(carattere -> carattere >= '0' && carattere <= '9');
    }

    private static boolean visibile(int carattere) {
        return !Character.isWhitespace(carattere) && !Character.isSpaceChar(carattere)
                && !Character.isISOControl(carattere) && Character.getType(carattere) != Character.FORMAT;
    }

    /** Il testo semplice come lo mostrava la pagina prima della barra: un paragrafo per blocco, a capo compresi. */
    private static String paragrafi(String testo) {
        if (testo == null) {
            return "";
        }
        return PARAGRAFI.splitAsStream(testo).map(String::strip).filter(paragrafo -> !paragrafo.isEmpty())
                .map(paragrafo -> "<p>" + senzaHtml(paragrafo) + "</p>\n").collect(Collectors.joining());
    }

    private static String senzaHtml(String testo) {
        StringBuilder sicuro = new StringBuilder(testo.length());
        for (char carattere : testo.toCharArray()) {
            switch (carattere) {
                case '&' -> sicuro.append("&amp;");
                case '<' -> sicuro.append("&lt;");
                case '>' -> sicuro.append("&gt;");
                case '"' -> sicuro.append("&quot;");
                case '\'' -> sicuro.append("&#39;");
                default -> sicuro.append(carattere);
            }
        }
        return sicuro.toString();
    }

    /** I collegamenti si aprono in un'altra scheda, senza dare alla pagina aperta un riferimento a PICUS. */
    private static void attributi(Node nodo, String tag, Map<String, String> attributi) {
        if (nodo instanceof Link) {
            attributi.put("target", "_blank");
            attributi.put("rel", "noopener noreferrer");
        }
    }

    /** Seconda difesa: ogni indirizzo che arriva all'HTML è ammesso, altrimenti resta vuoto. */
    private static final class SoloIndirizziAmmessi implements UrlSanitizer {

        @Override
        public String sanitizeLinkUrl(String url) {
            return indirizzoAmmesso(url) ? url : "";
        }

        @Override
        public String sanitizeImageUrl(String url) {
            return "";
        }
    }

    /**
     * Prepara il documento per la pagina: i titoli scendono di un livello, le immagini diventano collegamenti, i
     * collegamenti con un indirizzo non ammesso lasciano solo il loro testo e si ricordano per l'anteprima, le
     * definizioni di riferimento restano testo e un collegamento senza testo mostra il suo indirizzo.
     */
    private static final class AdattaPerLaPagina extends AbstractVisitor {

        private final String sorgente;
        private final List<String> collegamentiNonValidi = new ArrayList<>();

        AdattaPerLaPagina(String sorgente) {
            this.sorgente = sorgente;
        }

        @Override
        public void visit(Heading titolo) {
            titolo.setLevel(Math.min(6, titolo.getLevel() + 1));
            visitChildren(titolo);
        }

        /**
         * «[Turno]: 15:00» per CommonMark è la definizione di un riferimento e non si vede: nelle comunicazioni resta
         * la riga scritta, come testo.
         */
        @Override
        public void visit(LinkReferenceDefinition definizione) {
            Paragraph paragrafo = new Paragraph();
            List<SourceSpan> righe = definizione.getSourceSpans();
            for (int i = 0; i < righe.size(); i++) {
                if (i > 0) {
                    paragrafo.appendChild(new SoftLineBreak());
                }
                SourceSpan riga = righe.get(i);
                paragrafo.appendChild(new Text(sorgente.substring(riga.getInputIndex(),
                        riga.getInputIndex() + riga.getLength())));
            }
            definizione.insertBefore(paragrafo);
            definizione.unlink();
        }

        @Override
        public void visit(Link collegamento) {
            visitChildren(collegamento);
            String indirizzo = collegamento.getDestination();
            boolean senzaTesto = senzaTesto(collegamento);
            if (indirizzoAmmesso(indirizzo)) {
                if (senzaTesto) {
                    collegamento.appendChild(new Text(indirizzoDaMostrare(indirizzo)));
                }
                return;
            }
            if (senzaTesto) {
                // «[](url)» lasciato dalla barra mostra «url», così chi scrive vede che cosa sistemare.
                if (!indirizzo.isBlank()) {
                    collegamentiNonValidi.add(indirizzo);
                    collegamento.insertBefore(new Text(indirizzo));
                }
                collegamento.unlink();
                return;
            }
            collegamentiNonValidi.add(testoDi(collegamento));
            sostituisciConIFigli(collegamento);
        }

        /** Dentro un collegamento l'immagine lascia solo il suo testo: un collegamento non ne contiene un altro. */
        @Override
        public void visit(Image immagine) {
            visitChildren(immagine);
            if (!indirizzoAmmesso(immagine.getDestination()) || dentroUnCollegamento(immagine)) {
                sostituisciConIFigli(immagine);
                return;
            }
            Link collegamento = new Link(immagine.getDestination(), immagine.getTitle());
            Node figlio = immagine.getFirstChild();
            while (figlio != null) {
                Node prossimo = figlio.getNext();
                collegamento.appendChild(figlio);
                figlio = prossimo;
            }
            if (senzaTesto(collegamento)) {
                collegamento.appendChild(new Text(indirizzoDaMostrare(immagine.getDestination())));
            }
            immagine.insertBefore(collegamento);
            immagine.unlink();
        }

        private static String indirizzoDaMostrare(String indirizzo) {
            String ripulito = indirizzo.strip();
            return ripulito.regionMatches(true, 0, POSTA, 0, POSTA.length())
                    ? ripulito.substring(POSTA.length()) : ripulito;
        }

        private static boolean senzaTesto(Node nodo) {
            return testoDi(nodo).codePoints().noneMatch(TestoComunicazione::visibile);
        }

        private static String testoDi(Node nodo) {
            SoloTesto testo = new SoloTesto();
            nodo.accept(testo);
            return testo.testo();
        }

        private static boolean dentroUnCollegamento(Node nodo) {
            for (Node genitore = nodo.getParent(); genitore != null; genitore = genitore.getParent()) {
                if (genitore instanceof Link) {
                    return true;
                }
            }
            return false;
        }

        private static void sostituisciConIFigli(Node nodo) {
            Node figlio = nodo.getFirstChild();
            while (figlio != null) {
                Node prossimo = figlio.getNext();
                nodo.insertBefore(figlio);
                figlio = prossimo;
            }
            nodo.unlink();
        }
    }

    /** Raccoglie il testo dei nodi, con uno spazio tra un blocco e l'altro e al posto degli a capo. */
    private static final class SoloTesto extends AbstractVisitor {

        private final StringBuilder testo = new StringBuilder();

        String testo() {
            return SPAZI.matcher(testo).replaceAll(" ").strip();
        }

        @Override
        public void visit(Text nodo) {
            testo.append(nodo.getLiteral());
        }

        @Override
        public void visit(Code nodo) {
            testo.append(nodo.getLiteral());
        }

        @Override
        public void visit(FencedCodeBlock nodo) {
            testo.append(' ').append(nodo.getLiteral()).append(' ');
        }

        @Override
        public void visit(IndentedCodeBlock nodo) {
            testo.append(' ').append(nodo.getLiteral()).append(' ');
        }

        @Override
        public void visit(HtmlInline nodo) {
            testo.append(nodo.getLiteral());
        }

        @Override
        public void visit(HtmlBlock nodo) {
            testo.append(' ').append(nodo.getLiteral()).append(' ');
        }

        @Override
        public void visit(SoftLineBreak nodo) {
            testo.append(' ');
        }

        @Override
        public void visit(HardLineBreak nodo) {
            testo.append(' ');
        }

        @Override
        protected void visitChildren(Node genitore) {
            boolean blocco = genitore instanceof Block;
            if (blocco) {
                testo.append(' ');
            }
            super.visitChildren(genitore);
            if (blocco) {
                testo.append(' ');
            }
        }
    }
}
