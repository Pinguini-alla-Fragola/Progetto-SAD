'use strict';

const { readFileSync } = require('node:fs');
const path = require('node:path');

/**
 * Indirizzo di PICUS e degli aggiornamenti, da app/configurazione.json (copiato in pagine/ da «npm run prepara»).
 * Solo durante lo sviluppo PICUS_INDIRIZZO può puntare a un'altra istanza, per esempio http://localhost:8080.
 */
function leggiConfigurazione(impacchettata) {
    const file = path.join(__dirname, '..', 'pagine', 'configurazione.json');
    const configurazione = JSON.parse(readFileSync(file, 'utf8'));
    const indirizzo = !impacchettata && process.env.PICUS_INDIRIZZO
        ? process.env.PICUS_INDIRIZZO
        : configurazione.indirizzo;
    return {
        indirizzo: new URL(indirizzo).href,
        aggiornamenti: configurazione.aggiornamenti.replace(/\/+$/, ''),
        paginaNonRaggiungibile: path.join(__dirname, '..', 'pagine', 'non-raggiungibile.html'),
    };
}

module.exports = { leggiConfigurazione };
