import { initOfferteLatoOpt } from './offerte-lato-opt.js';
import { initOfferteLatoBanco } from './offerte-lato-banco.js';
import { EVENTI, pubblica } from './eventi-area.js';

/** Collega le viste delle offerte OPT lato organizzazione partner e lato Banco (#167). */
export function initOfferteOpt(area) {
    if (area === 'opt') return initOfferteLatoOpt();
    if (area === 'banco') return initOfferteLatoBanco();
}

/** Le OPT sono cambiate: chi le elenca, come la consultazione delle offerte del Banco, le rilegge. */
export function aggiornaOptOfferteBanco(vociRubrica = null) {
    pubblica(EVENTI.OPT_AGGIORNATE, vociRubrica);
}
