/**
 * Area delle richieste di disponibilità ricevute da OPT e operatori (avvisi-disponibilita-area.js): dati come li
 * dà il server, il documento con la struttura del template e un fetch finto che risponde come le API reali.
 */
import { NodoFinto } from './dom-finto.mjs';
import { sostituisciGlobali } from './ambiente.mjs';

/** Avviso di {@code /api/avvisi} legato a un contatto. */
export const avviso = (tipo, contattoId, registratoIl = '2026-10-01T08:00:00Z') =>
    ({ id: tipo + '-' + contattoId, tipo, richiestaId: 'r-' + contattoId, contattoId, registratoIl });

/** Dettaglio di un contatto come lo dà la lettura in blocco {@code /api/contatti-disponibilita?ids=}. */
export const dettaglio = (id, esito, {
    inviatoIl = '2026-10-01T08:00:00Z', assegnato = false, rispondibile = esito === 'IN_ATTESA', tipo = 'PERSONA'
} = {}) => ({
    contatto: { id, richiestaId: 'r-' + id, erogatoreId: 'erogatore', ambito: 'STESSO_COMUNE', esito, inviatoIl },
    misuraId: 1, nomeMisura: 'Ascolto ' + id, tipoDestinatario: tipo, comuneCodice: 'napoli', rispondibile, assegnato
});

/** Un avviso di richiesta per ciascun contatto. */
export const avvisiDi = contatti => contatti.map(({ contatto }) => avviso('RICHIESTA_DISPONIBILITA', contatto.id));

/**
 * La struttura che conta del template: l'elenco delle schede con il badge nel pulsante delle disponibilità, il testo
 * per i lettori di schermo accanto e il pannello con conteggio, stato ed elenco. Il badge parte nascosto, come esce
 * dal server. Con {@code pannelloNascosto} il pannello è chiuso, come quando è selezionata «Richieste inviate».
 */
export function installaDocumento(t, { pannelloNascosto = false } = {}) {
    const body = new NodoFinto('body');
    const elencoSchede = new NodoFinto('div');
    const schedaDisponibilita = new NodoFinto('button', { id: 'richieste-tab-assegnazioni' });
    const badge = new NodoFinto('span', { id: 'contatore-disponibilita' });
    badge.hidden = true;
    schedaDisponibilita.append(badge);
    elencoSchede.append(schedaDisponibilita);
    const attesa = new NodoFinto('span', { id: 'attesa-disponibilita' });
    const pannello = new NodoFinto('div', { id: 'richieste-view-assegnazioni' });
    pannello.hidden = pannelloNascosto;
    const conteggio = new NodoFinto('span');
    conteggio.dataset = { conteggio: 'assegnazioni' };
    const stato = new NodoFinto('p', { id: 'stato-disponibilita' });
    const box = new NodoFinto('div', { id: 'assegnazioni', classe: 'picus-list' });
    pannello.append(conteggio, stato, box);
    body.append(elencoSchede, attesa, pannello);
    const doc = {
        body,
        activeElement: null,
        addEventListener() {},
        getElementById: id => body.querySelector('#' + id),
        querySelector: selettore => body.querySelector(selettore),
        querySelectorAll: selettore => body.querySelectorAll(selettore),
        createElement: tag => new NodoFinto(tag),
        createElementNS: (_, tag) => new NodoFinto(tag),
        createTextNode: testo => Object.assign(new NodoFinto('#text'), { textContent: String(testo) })
    };
    // Le opzioni della dimensione di pagina nell'elenco.
    const Option = function Option(testo, valore) { return Object.assign(new NodoFinto('option'), { textContent: testo, value: valore }); };
    sostituisciGlobali(t, { document: doc, Option });
    return { doc, box, stato, badge, attesa, pannello, schedaDisponibilita, conteggio };
}

/**
 * fetch finto che si comporta come il server. Avvisi e contatti si possono cambiare fra una lettura e l'altra
 * ({@code server.avvisi}, {@code server.contatti}); un contatto assente è uno che il server omette perché di altri.
 * {@code server.risposte} registra i POST delle risposte, {@code server.letture} gli id di ogni lettura in blocco come
 * li ha inviati la pagina, ripetizioni comprese; la risposta, come quella reale, contiene ogni contatto una volta.
 * {@code risposta} sostituisce l'esito del POST; {@code attendi} trattiene la risposta di una lettura in blocco già
 * fatta: il server l'ha letta prima, arriva dopo, con i dati di allora.
 */
export function serverFinto(t, { avvisi, contatti, risposta, attendi = () => {} }) {
    const server = {
        avvisi,
        contatti: new Map(contatti.map(contatto => [contatto.contatto.id, contatto])),
        risposte: [],
        letture: []
    };
    t.mock.method(globalThis, 'fetch', async (url, opzioni = {}) => {
        if (url === '/api/avvisi') return Response.json(server.avvisi);
        if (url === '/api/catalogo/comuni') return Response.json([{ codice: 'napoli', nome: 'Napoli' }]);
        if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });
        if (url.startsWith('/api/contatti-disponibilita?ids=')) {
            const ids = decodeURIComponent(url.split('?ids=')[1]).split(',');
            server.letture.push(ids);
            // Come ConsultazioneInBlocco: ogni contatto una volta, nell'ordine della richiesta. Il corpo si fissa
            // qui, prima dell'attesa: una risposta trattenuta porta i dati letti allora, non quelli cambiati dopo.
            const letta = Response.json([...new Set(ids)].map(id => server.contatti.get(id)).filter(Boolean));
            await attendi();
            return letta;
        }
        const trovato = url.match(/^\/api\/contatti-disponibilita\/([^/]+)\/risposta$/);
        if (trovato) {
            const corpo = JSON.parse(opzioni.body);
            server.risposte.push({ id: trovato[1], ...corpo });
            if (risposta) return risposta(trovato[1], corpo);
            const aggiornato = dettaglio(trovato[1], corpo.disponibile ? 'DISPONIBILE' : 'NON_DISPONIBILE');
            server.contatti.set(trovato[1], aggiornato);
            return Response.json(aggiornato.contatto);
        }
        throw new Error('Lettura inattesa: ' + url);
    });
    return server;
}

let giro = 0;
/** Ogni test ha il suo modulo: l'elenco non ricorda la firma dell'elenco mostrato da un altro test. */
export const moduloArea = () => import('../../../main/resources/static/js/avvisi-disponibilita-area.js?giro=' + ++giro);
