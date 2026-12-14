package it.unina.picus.monitoraggio.interno.applicazione;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import it.unina.picus.monitoraggio.api.LettureMonitoraggioApi;
import it.unina.picus.monitoraggio.interno.dominio.Attivita;
import it.unina.picus.monitoraggio.interno.dominio.Scheda;
import it.unina.picus.monitoraggio.interno.dominio.TipoScheda;
import it.unina.picus.monitoraggio.interno.dominio.TotaliTrimestre.Somme;
import it.unina.picus.monitoraggio.interno.dominio.Trimestre;
import it.unina.picus.monitoraggio.interno.dominio.Voce;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Letture del monitoraggio dal modulo locale, quando la rendicontazione non è un servizio separato. Usa gli stessi casi
 * d'uso delle pagine e ne tiene solo stati, date e numeri.
 */
@Service
@ConditionalOnProperty(name = "picus.rendicontazione.remota", havingValue = "false", matchIfMissing = true)
class ServizioLettureMonitoraggio implements LettureMonitoraggioApi {

    private final RiepilogoTrimestri riepiloghi;
    private final CompilazioneSchede compilazione;

    ServizioLettureMonitoraggio(RiepilogoTrimestri riepiloghi, CompilazioneSchede compilazione) {
        this.riepiloghi = riepiloghi;
        this.compilazione = compilazione;
    }

    @Override
    public QuadroTrimestre quadro(IdentitaAutenticata attore, int anno, int trimestre) {
        RiepilogoTrimestre riepilogo = riepiloghi.riepilogo(attore, Trimestre.leggi(anno, trimestre));
        var complessive = riepilogo.totali().complessive();
        return new QuadroTrimestre(periodo(riepilogo.trimestre()), avanzamento(riepilogo, TipoScheda.OPERATORE),
                avanzamento(riepilogo, TipoScheda.OPT),
                new OreECosto(complessive.schede(), complessive.ore(), complessive.costo()));
    }

    @Override
    public InviiMancanti mancanti(IdentitaAutenticata attore, int anno, int trimestre) {
        Trimestre scelto = Trimestre.leggi(anno, trimestre);
        var opt = riepiloghi.invii(attore, scelto, TipoScheda.OPT, FiltroInvii.MANCANTI, "",
                new Paginazione(0, OPT_MANCANTI_MASSIME));
        var operatori = riepiloghi.invii(attore, scelto, TipoScheda.OPERATORE, FiltroInvii.MANCANTI, "",
                new Paginazione(0, 1));
        return new InviiMancanti(periodo(scelto), opt.elementi().stream().map(Invio::nome).toList(), opt.totale(),
                operatori.totale());
    }

    @Override
    public StatoScheda scheda(IdentitaAutenticata attore, Integer anno, Integer trimestre) {
        Trimestre scelto = anno == null && trimestre == null ? null : Trimestre.leggi(anno, trimestre);
        ModuloScheda modulo = compilazione.modulo(attore, scelto);
        Scheda inviata = modulo.inviata();
        DisponibilitaRettifica rettifica = modulo.rettifica();
        List<Periodo> inviati = modulo.inviati().stream().map(ServizioLettureMonitoraggio::periodo).toList();
        if (inviata == null) {
            return new StatoScheda(periodo(modulo.trimestre()), false, null, null, null, Map.of(),
                    rettifica.stato().name(), rettifica.scadenza(), periodo(modulo.ultimoConcluso()), inviati);
        }
        return new StatoScheda(periodo(modulo.trimestre()), true, inviata.sintesi().versione().numero(),
                inviata.sintesi().inviataIl(), inviata.sintesi().versione().rettificataIl(),
                attivita(inviata.dati().attivita()), rettifica.stato().name(), rettifica.scadenza(),
                periodo(modulo.ultimoConcluso()), inviati);
    }

    private static Avanzamento avanzamento(RiepilogoTrimestre riepilogo, TipoScheda tipo) {
        RiepilogoTrimestre.Avanzamento conteggio = riepilogo.avanzamento().get(tipo);
        Somme somme = riepilogo.totali().perTipo().get(tipo);
        Map<String, Long> voci = new LinkedHashMap<>();
        for (Voce voce : Voce.values()) {
            voci.put(voce.name(), somme.di(voce));
        }
        return new Avanzamento(conteggio.ricevute(), conteggio.attese(), voci,
                somme.destinatari());
    }

    private static Periodo periodo(Trimestre trimestre) {
        return new Periodo(trimestre.anno(), trimestre.numero());
    }

    /** I numeri dell'attività con i nomi del contratto JSON della scheda, per esempio {@code nuclei.incontrati}. */
    static Map<String, Integer> attivita(Attivita attivita) {
        Map<String, Integer> numeri = new LinkedHashMap<>();
        numeri.put("nuclei.incontrati", attivita.nuclei().incontrati());
        numeri.put("nuclei.serviziPubblici", attivita.nuclei().serviziPubblici());
        numeri.put("nuclei.serviziPrivati", attivita.nuclei().serviziPrivati());
        numeri.put("destinatari.donne", attivita.destinatari().donne());
        numeri.put("destinatari.uomini", attivita.destinatari().uomini());
        numeri.put("eta.minori", attivita.eta().minori());
        numeri.put("eta.da18a29", attivita.eta().da18a29());
        numeri.put("eta.da30a64", attivita.eta().da30a64());
        numeri.put("eta.da65", attivita.eta().da65());
        numeri.put("diCui.disabilita", attivita.diCui().disabilita());
        numeri.put("diCui.paesiTerzi", attivita.diCui().paesiTerzi());
        numeri.put("diCui.stranieriMinoranze", attivita.diCui().stranieriMinoranze());
        numeri.put("diCui.senzaDimora", attivita.diCui().senzaDimora());
        return numeri;
    }
}
