// Annulla le richieste ancora "Creata" lasciate dai test (riconosciute dal marcatore nella descrizione).
// Le richieste restano in archivio come Annullate: per tornare allo stato iniziale serve il ripristino del database.
import { BASE, MARCATORE, vietaDemo } from './lib/config.js';
import { chiama, json } from './lib/client.js';
import { prepara, smonta } from './lib/preparazione.js';

vietaDemo('pulizia.js');

export const options = { vus: 1, iterations: 1, setupTimeout: '5m' };
export const setup = prepara;
export const teardown = smonta;

export default function (data) {
    const visti = new Set();
    for (const s of data.sessioni.opt) {
        if (visti.has(s.email)) continue;
        visti.add(s.email);
        const ids = [];
        for (let pagina = 0; ; pagina++) {
            const corpo = json(chiama(s, 'GET', `/api/richieste/mie?stato=creata&dimensione=100&pagina=${pagina}`)) || {};
            ids.push(...(corpo.elementi || []).map((r) => r.id));
            if (!corpo.elementi || corpo.elementi.length < 100) break;
        }
        let annullate = 0;
        for (const id of ids) {
            const dettaglio = chiama(s, 'GET', `/api/richieste/${id}`, { nome: 'GET /api/richieste/{id}' });
            if (!String(dettaglio.body).includes(MARCATORE)) continue;
            if (chiama(s, 'POST', `/api/richieste/${id}/annullamento`, { nome: 'POST .../annullamento' }).ok) annullate++;
        }
        console.log(`${s.email}: ${annullate} richieste di collaudo annullate su ${ids.length} in stato Creata (${BASE})`);
    }
}
