import { initOfferteLatoOpt } from './offerte-lato-opt.js';
import { initOfferteLatoBanco } from './offerte-lato-banco.js';

export { aggiornaCatalogoOfferteBanco, aggiornaOptOfferteBanco } from './offerte-lato-banco.js';

/** Collega le viste delle offerte OPT lato organizzazione partner e lato Banco (#167). */
export function initOfferteOpt(area) {
    if (area === 'opt') return initOfferteLatoOpt();
    if (area === 'banco') return initOfferteLatoBanco();
}
