package it.unina.picus.monitoraggio.interno.dominio;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import it.unina.picus.monitoraggio.interno.dominio.DatiRicevuti.AttivitaRicevuta;
import it.unina.picus.monitoraggio.interno.dominio.DatiRicevuti.DestinatariRicevuti;
import it.unina.picus.monitoraggio.interno.dominio.DatiRicevuti.DiCuiRicevuti;
import it.unina.picus.monitoraggio.interno.dominio.DatiRicevuti.EtaRicevuta;
import it.unina.picus.monitoraggio.interno.dominio.DatiRicevuti.InquadramentoRicevuto;
import it.unina.picus.monitoraggio.interno.dominio.DatiRicevuti.NucleiRicevuti;
import it.unina.picus.monitoraggio.interno.dominio.DatiRicevuti.OreRicevute;
import it.unina.picus.shared.Testo;
import it.unina.picus.shared.Testo.Impaginazione;

/**
 * Regole della scheda, uguali al primo invio e nelle rettifiche. Ogni numero è un intero da 0 a
 * {@value #MASSIMO_NUMERO}, zero compreso: un numero mancante è un errore, mai uno zero. Le quadrature sono quelle del
 * modello del committente: le fasce d'età fanno il totale dei destinatari (donne più uomini), ogni «di cui» non lo
 * supera e i nuclei accompagnati non superano quelli incontrati. L'operatore dichiara almeno una figura professionale,
 * ciascuna una volta sola e con le sue ore; le ore del trimestre sono la loro somma. Gli errori arrivano tutti
 * insieme, ciascuno con il percorso del campo nel corpo JSON.
 */
public final class RegoleScheda {

    /** Numero più alto accettato per ogni voce dell'attività. */
    public static final int MASSIMO_NUMERO = 999_999;
    /** Ore di un trimestre di 92 giorni. */
    public static final BigDecimal ORE_MASSIME = new BigDecimal("2208");
    /** Costo orario lordo più alto accettato, in euro. */
    public static final BigDecimal COSTO_MASSIMO = new BigDecimal("9999.99");
    /** Caratteri del luogo di nascita. */
    public static final int LUNGHEZZA_LUOGO = 100;

    private static final LocalDate NASCITA_MINIMA = LocalDate.of(1900, 1, 1);
    private static final int ETA_MINIMA = 16;
    private static final String INQUADRAMENTO = "inquadramento.";
    private static final String FIGURE = "figure";
    private static final String ORE_FUORI_LIMITE = "Usa un numero di ore fino a 2.208, con al massimo due decimali.";
    private static final String NUCLEI = "attivita.nuclei.";
    private static final String DESTINATARI = "attivita.destinatari.";
    private static final String ETA = "attivita.eta.";
    private static final String DI_CUI = "attivita.diCui.";

    private RegoleScheda() {
    }

    /**
     * Controlla i dati ricevuti per il tipo di scheda di chi li invia.
     *
     * @param tipo tipo di scheda di chi la invia
     * @param ricevuti dati ricevuti, anche incompleti
     * @param oggi giorno corrente a Roma, per la data di nascita
     * @param ammesse figure professionali che l'operatore può dichiarare, nell'ordine dell'elenco del Banco: le attive
     *        e, in una rettifica, quelle che la scheda dichiara già
     * @return i dati controllati, con il luogo di nascita senza spazi ai bordi, ore e costo con due decimali e le
     *         figure nell'ordine dell'elenco
     * @throws DatiSchedaNonValidiException con un messaggio per ogni campo da correggere
     */
    public static DatiScheda verifica(TipoScheda tipo, DatiRicevuti ricevuti, LocalDate oggi,
            List<FiguraProfessionale> ammesse) {
        ErroriCampi errori = new ErroriCampi();
        DatiRicevuti dati = ricevuti == null ? DatiRicevuti.NESSUNO : ricevuti;
        Inquadramento inquadramento = null;
        List<OreFigura> figure = List.of();
        if (tipo == TipoScheda.OPERATORE) {
            inquadramento = inquadramento(dati.inquadramento(), oggi, errori);
            figure = figure(dati.figure(), ammesse, errori);
        } else {
            soloAttivita(dati, errori);
        }
        verificaAttivita(dati.attivita(), errori);
        errori.lancia();
        return new DatiScheda(inquadramento, figure, attivita(dati.attivita()));
    }

    private static void soloAttivita(DatiRicevuti dati, ErroriCampi errori) {
        if (dati.inquadramento() != null) {
            errori.aggiungi("inquadramento", "Le OPT non indicano inquadramento e dati personali.");
        }
        if (dati.figure() != null) {
            errori.aggiungi(FIGURE, "Le OPT non indicano figure professionali e ore.");
        }
    }

    /**
     * Le figure dichiarate, ognuna una volta sola, scelta fra le ammesse e con le sue ore; la somma non supera le ore
     * di un trimestre. Il risultato segue l'ordine dell'elenco del Banco, non quello in cui sono state aggiunte.
     */
    private static List<OreFigura> figure(List<OreRicevute> ricevute, List<FiguraProfessionale> ammesse,
            ErroriCampi errori) {
        if (ricevute == null || ricevute.isEmpty()) {
            errori.aggiungi(FIGURE, "Aggiungi almeno una figura professionale con le sue ore.");
            return List.of();
        }
        if (ricevute.size() > RegoleFigure.MASSIMO_FIGURE) {
            errori.aggiungi(FIGURE, "Usa al massimo " + RegoleFigure.MASSIMO_FIGURE + " figure professionali.");
            return List.of();
        }
        Map<UUID, Integer> posizioni = new HashMap<>();
        for (int posizione = 0; posizione < ammesse.size(); posizione++) {
            posizioni.put(ammesse.get(posizione).id(), posizione);
        }
        List<OreFigura> figure = new ArrayList<>();
        Set<UUID> scelte = new HashSet<>();
        for (int indice = 0; indice < ricevute.size(); indice++) {
            OreRicevute ricevuta = ricevute.get(indice) == null ? new OreRicevute(null, null) : ricevute.get(indice);
            String campo = FIGURE + "[" + indice + "].";
            Integer posizione = figura(ricevuta.figura(), posizioni, scelte, campo, errori);
            BigDecimal ore = decimale(errori, campo + "ore", ricevuta.ore(), ORE_MASSIME,
                    "Indica le ore prestate in questa figura.", ORE_FUORI_LIMITE);
            if (posizione != null && ore != null) {
                FiguraProfessionale scelta = ammesse.get(posizione);
                figure.add(new OreFigura(scelta.id(), scelta.nome(), ore));
            }
        }
        BigDecimal totale = figure.stream().map(OreFigura::ore).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (totale.compareTo(ORE_MASSIME) > 0) {
            errori.aggiungi(FIGURE, String.format(Locale.ITALY,
                    "Le ore delle figure fanno %,.2f: in un trimestre non possono superare 2.208.", totale));
        }
        figure.sort(Comparator.comparing(voce -> posizioni.get(voce.figura())));
        return figure;
    }

    private static Integer figura(UUID figura, Map<UUID, Integer> posizioni, Set<UUID> scelte, String campo,
            ErroriCampi errori) {
        if (figura == null) {
            errori.aggiungi(campo + "figura", "Scegli la figura professionale.");
            return null;
        }
        Integer posizione = posizioni.get(figura);
        if (posizione == null) {
            errori.aggiungi(campo + "figura", "Questa figura non si può più scegliere: scegline un'altra.");
            return null;
        }
        if (!scelte.add(figura)) {
            errori.aggiungi(campo + "figura", "Hai già aggiunto questa figura.");
            return null;
        }
        return posizione;
    }

    private static Inquadramento inquadramento(InquadramentoRicevuto ricevuto, LocalDate oggi, ErroriCampi errori) {
        InquadramentoRicevuto dati = ricevuto == null ? InquadramentoRicevuto.NESSUNO : ricevuto;
        String luogo = luogo(dati.luogoNascita(), errori);
        dataNascita(dati.dataNascita(), oggi, errori);
        if (dati.contratto() == null) {
            errori.aggiungi(INQUADRAMENTO + "contratto", "Scegli la tipologia di contratto.");
        } else if (dati.contratto().dipendente() && dati.livello() == null) {
            errori.aggiungi(INQUADRAMENTO + "livello", "Scegli il livello: per un contratto da dipendente serve.");
        }
        BigDecimal costo = decimale(errori, INQUADRAMENTO + "costoOrario", dati.costoOrario(), COSTO_MASSIMO,
                "Indica il costo orario lordo.", "Usa un importo fino a 9.999,99 €, con al massimo due decimali.");
        return new Inquadramento(luogo, dati.dataNascita(), dati.contratto(), dati.livello(), costo);
    }

    private static String luogo(String ricevuto, ErroriCampi errori) {
        String luogo = ricevuto == null ? "" : ricevuto.strip();
        if (luogo.isEmpty()) {
            errori.aggiungi(INQUADRAMENTO + "luogoNascita", "Indica il luogo di nascita.");
        } else if (luogo.length() > LUNGHEZZA_LUOGO
                || Testo.contieneCaratteriDiControllo(luogo, Impaginazione.VIETATA)) {
            errori.aggiungi(INQUADRAMENTO + "luogoNascita", "Usa al massimo 100 caratteri, senza caratteri speciali.");
        }
        return luogo;
    }

    private static void dataNascita(LocalDate data, LocalDate oggi, ErroriCampi errori) {
        if (data == null) {
            errori.aggiungi(INQUADRAMENTO + "dataNascita", "Indica la data di nascita.");
        } else if (data.isBefore(NASCITA_MINIMA) || data.isAfter(oggi.minusYears(ETA_MINIMA))) {
            errori.aggiungi(INQUADRAMENTO + "dataNascita", "Controlla la data di nascita.");
        }
    }

    private static BigDecimal decimale(ErroriCampi errori, String campo, BigDecimal valore, BigDecimal massimo,
            String mancante, String fuoriLimite) {
        if (valore == null) {
            errori.aggiungi(campo, mancante);
            return null;
        }
        if (valore.signum() < 0 || valore.compareTo(massimo) > 0 || valore.stripTrailingZeros().scale() > 2) {
            errori.aggiungi(campo, fuoriLimite);
            return null;
        }
        return valore.setScale(2);
    }

    private static void verificaAttivita(AttivitaRicevuta attivita, ErroriCampi errori) {
        nuclei(attivita.nuclei(), errori);
        DestinatariRicevuti destinatari = attivita.destinatari();
        EtaRicevuta eta = attivita.eta();
        DiCuiRicevuti diCui = attivita.diCui();
        boolean totaleNoto = numeri(errori, DESTINATARI, List.of("donne", "uomini"),
                destinatari.donne(), destinatari.uomini());
        boolean etaNota = numeri(errori, ETA, List.of("minori", "da18a29", "da30a64", "da65"),
                eta.minori(), eta.da18a29(), eta.da30a64(), eta.da65());
        boolean diCuiNoti = numeri(errori, DI_CUI, List.of("disabilita", "paesiTerzi", "stranieriMinoranze",
                "senzaDimora"), diCui.disabilita(), diCui.paesiTerzi(), diCui.stranieriMinoranze(), diCui.senzaDimora());
        if (!totaleNoto) {
            return;
        }
        int totale = destinatari.donne() + destinatari.uomini();
        int somma = etaNota ? eta.minori() + eta.da18a29() + eta.da30a64() + eta.da65() : 0;
        if (etaNota && somma != totale) {
            errori.aggiungi("attivita.eta", String.format(Locale.ITALY,
                    "Le fasce d'età fanno %,d: devono fare %,d, come donne più uomini.", somma, totale));
        }
        if (diCuiNoti) {
            String oltre = String.format(Locale.ITALY, "Non può superare i destinatari finali (%,d).", totale);
            nonOltre(errori, DI_CUI + "disabilita", diCui.disabilita(), totale, oltre);
            nonOltre(errori, DI_CUI + "paesiTerzi", diCui.paesiTerzi(), totale, oltre);
            nonOltre(errori, DI_CUI + "stranieriMinoranze", diCui.stranieriMinoranze(), totale, oltre);
            nonOltre(errori, DI_CUI + "senzaDimora", diCui.senzaDimora(), totale, oltre);
        }
    }

    /** L'attività controllata: ogni numero c'è, perché un numero mancante ha già fermato la verifica. */
    private static Attivita attivita(AttivitaRicevuta ricevuta) {
        NucleiRicevuti nuclei = ricevuta.nuclei();
        DestinatariRicevuti destinatari = ricevuta.destinatari();
        EtaRicevuta eta = ricevuta.eta();
        DiCuiRicevuti diCui = ricevuta.diCui();
        return new Attivita(new Nuclei(nuclei.incontrati(), nuclei.serviziPubblici(), nuclei.serviziPrivati()),
                new Destinatari(destinatari.donne(), destinatari.uomini()),
                new FasceEta(eta.minori(), eta.da18a29(), eta.da30a64(), eta.da65()),
                new DiCui(diCui.disabilita(), diCui.paesiTerzi(), diCui.stranieriMinoranze(), diCui.senzaDimora()));
    }

    private static void nuclei(NucleiRicevuti nuclei, ErroriCampi errori) {
        boolean noti = numeri(errori, NUCLEI, List.of("incontrati", "serviziPubblici", "serviziPrivati"),
                nuclei.incontrati(), nuclei.serviziPubblici(), nuclei.serviziPrivati());
        if (noti) {
            String oltre = String.format(Locale.ITALY, "Non può superare i nuclei incontrati (%,d).", nuclei.incontrati());
            nonOltre(errori, NUCLEI + "serviziPubblici", nuclei.serviziPubblici(), nuclei.incontrati(), oltre);
            nonOltre(errori, NUCLEI + "serviziPrivati", nuclei.serviziPrivati(), nuclei.incontrati(), oltre);
        }
    }

    /** Controlla ogni numero, anche dopo un errore, così il client li vede tutti insieme. */
    private static boolean numeri(ErroriCampi errori, String gruppo, List<String> campi, Integer... valori) {
        boolean validi = true;
        for (int indice = 0; indice < valori.length; indice++) {
            boolean valido = numero(errori, gruppo + campi.get(indice), valori[indice]);
            validi = validi && valido;
        }
        return validi;
    }

    private static boolean numero(ErroriCampi errori, String campo, Integer valore) {
        if (valore == null) {
            errori.aggiungi(campo, "Indica un numero, anche 0.");
            return false;
        }
        if (valore < 0 || valore > MASSIMO_NUMERO) {
            errori.aggiungi(campo, "Usa un numero intero da 0 a 999.999.");
            return false;
        }
        return true;
    }

    private static void nonOltre(ErroriCampi errori, String campo, int valore, int massimo, String messaggio) {
        if (valore > massimo) {
            errori.aggiungi(campo, messaggio);
        }
    }
}
