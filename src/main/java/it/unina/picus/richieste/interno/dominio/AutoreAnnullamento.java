package it.unina.picus.richieste.interno.dominio;

import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta.Soggetti;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Chi ha annullato una pratica, come lo dice l'avviso: dell'autore lo storico conserva account e ruolo, e il legame
 * con la pratica dice se era la OPT richiedente o l'erogatore assegnato.
 */
public enum AutoreAnnullamento {
    /** Un account del Banco. */
    BANCO,
    /** La OPT che ha inviato la richiesta. */
    OPT_RICHIEDENTE,
    /** L'erogatore assegnato, OPT o operatore. */
    EROGATORE,
    /** Il sistema, dopo la revoca dell'erogatore assegnato. */
    AUTOMATICO;

    /**
     * Autore dell'annullamento registrato nello storico.
     *
     * @param origine transizione verso Annullata
     * @param soggetti titolare ed erogatore della pratica
     * @return autore; un comando senza account è l'annullamento automatico
     */
    public static AutoreAnnullamento di(OrigineTransizione origine, Soggetti soggetti) {
        if (origine.attoreId() == null) {
            return AUTOMATICO;
        }
        if (origine.ruolo() == RuoloUtente.BANCO) {
            return BANCO;
        }
        return origine.attoreId().equals(soggetti.titolareId()) ? OPT_RICHIEDENTE : EROGATORE;
    }
}
