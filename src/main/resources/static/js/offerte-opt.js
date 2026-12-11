import { EVENTI, pubblica } from './eventi-area.js';

/** Le OPT sono cambiate: chi le elenca, come la consultazione delle offerte del Banco, le rilegge. */
export function aggiornaOptOfferteBanco(vociRubrica = null) {
    pubblica(EVENTI.OPT_AGGIORNATE, vociRubrica);
}
