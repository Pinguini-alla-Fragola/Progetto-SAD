package it.unina.picus.comunicazioni.web;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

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
import org.commonmark.node.Node;
import org.commonmark.node.SoftLineBreak;
import org.commonmark.node.Text;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.commonmark.renderer.html.UrlSanitizer;

/**
 * Testo delle comunicazioni. Il Banco lo scrive in Markdown con la barra di formattazione del modulo; chi lo legge
 * riceve HTML prodotto qui, mai quello scritto nel testo: tag e blocchi HTML restano testo, un'immagine diventa un
 * collegamento e restano solo i collegamenti {@code http}, {@code https} e {@code mailto}, che si aprono in un'altra
 * scheda. I titoli scendono di un livello, sotto l'oggetto della pagina. Un a capo singolo resta un a capo, come nelle
 * comunicazioni scritte prima della barra: il loro testo semplice si legge come allora.
 */
final class TestoComunicazione {

    /** Profondità massima di citazioni ed elenchi annidati: oltre, i segni restano testo e la pagina non si allunga. */
    private static final int MASSIMO_BLOCCHI_APERTI = 24;
    private static final int MASSIMO_ANNIDAMENTO_IN_RIGA = 16;
    private static final List<String> SCHEMI_AMMESSI = List.of("http://", "https://", "mailto:");
    private static final List<Extension> ESTENSIONI = List.of(TaskListItemsExtension.create(),
            AutolinkExtension.create());
    private static final Parser LETTORE = Parser.builder().extensions(ESTENSIONI)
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
     *         lasciato dalla barra o un indirizzo senza {@code https://}: restano testo semplice
     */
    record Resa(String html, List<String> collegamentiNonValidi) {

        Resa {
            collegamentiNonValidi = List.copyOf(collegamentiNonValidi);
        }
    }

    /** {@return il testo come HTML da mostrare; vuoto se il testo manca} */
    static String html(String testo) {
        return rendi(testo).html();
    }

    /** {@return il testo come HTML da mostrare, con i collegamenti che non hanno un indirizzo ammesso} */
    static Resa rendi(String testo) {
        if (testo == null || testo.isBlank()) {
            return new Resa("", List.of());
        }
        Node documento = LETTORE.parse(testo);
        AdattaPerLaPagina adatta = new AdattaPerLaPagina();
        documento.accept(adatta);
        return new Resa(HTML.render(documento), adatta.collegamentiNonValidi);
    }

    /**
     * {@return il testo senza i segni della formattazione, su una riga sola, per gli elenchi}: «**Entro** il
     * [modulo](https://…)» diventa «Entro il modulo».
     */
    static String anteprima(String testo) {
        if (testo == null || testo.isBlank()) {
            return "";
        }
        SoloTesto visitatore = new SoloTesto();
        LETTORE.parse(testo).accept(visitatore);
        return visitatore.testo();
    }

    /** {@return vero per gli indirizzi che il testo può collegare: {@code http}, {@code https} e {@code mailto}} */
    static boolean indirizzoAmmesso(String indirizzo) {
        String minuscolo = indirizzo == null ? "" : indirizzo.strip().toLowerCase(Locale.ROOT);
        return SCHEMI_AMMESSI.stream().anyMatch(schema -> minuscolo.startsWith(schema)
                && minuscolo.length() > schema.length());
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
     * Prepara il documento per la pagina: i titoli scendono di un livello, le immagini diventano collegamenti e i
     * collegamenti con un indirizzo non ammesso lasciano solo il loro testo, e si ricordano per l'anteprima.
     */
    private static final class AdattaPerLaPagina extends AbstractVisitor {

        private final List<String> collegamentiNonValidi = new ArrayList<>();

        @Override
        public void visit(Heading titolo) {
            titolo.setLevel(Math.min(6, titolo.getLevel() + 1));
            visitChildren(titolo);
        }

        @Override
        public void visit(Link collegamento) {
            visitChildren(collegamento);
            if (!indirizzoAmmesso(collegamento.getDestination())) {
                SoloTesto testo = new SoloTesto();
                collegamento.accept(testo);
                collegamentiNonValidi.add(testo.testo().isEmpty() ? collegamento.getDestination() : testo.testo());
                sostituisciConIFigli(collegamento);
            }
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
            if (figlio == null) {
                collegamento.appendChild(new Text(immagine.getDestination()));
            }
            while (figlio != null) {
                Node prossimo = figlio.getNext();
                collegamento.appendChild(figlio);
                figlio = prossimo;
            }
            immagine.insertBefore(collegamento);
            immagine.unlink();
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
            return testo.toString().replaceAll("\\s+", " ").strip();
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
