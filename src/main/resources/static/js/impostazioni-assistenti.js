import { iscrivi } from './aggiornamenti.js';
import { api } from './area-client.js';
import { collegaLevaImpostazione, leggiAOgniApertura, seguiImpostazioni } from './apertura-impostazioni.js';
import { confermaOperazione } from './conferma.js';
import { el } from './dom.js';
import { messaggioErrore, mostraEsito, mostraErroriForm, pulisciErroriForm } from './esiti-form.js';
import { formattaDataOra } from './formato-data.js';

const BASE = '/api/assistenti/impostazioni';

/** Ruoli con la loro levetta: gli identificativi dei nodi finiscono con il suffisso. */
export const RUOLI_ASSISTENTI = Object.freeze([['BANCO', 'banco'], ['OPT', 'opt'], ['OPERATORE', 'operatore']]);

/** {@return lo stato di un ruolo sotto la sua riga: la levetta dice già se è acceso} */
export function descriviRuoloAssistenti({ attivi, aggiornataIl }) {
    if (!aggiornataIl) return attivi ? '' : 'Spenti finché non li accendi';
    return `${attivi ? 'Accesi' : 'Spenti'} dal ${formattaDataOra(aggiornataIl)}`;
}

/** {@return la riga sotto un dominio ammesso} */
export const descriviDominio = ({ aggiuntoIl }) => `Ammesso dal ${formattaDataOra(aggiuntoIl)}`;

/**
 * Collega la scheda «Assistenti AI» delle impostazioni del Banco: una levetta per ruolo, che si cambia senza dialog
 * perché si riaccende quando si vuole, e l'elenco dei domini da cui un assistente può collegarsi. Togliere un dominio
 * chiede conferma: gli assistenti già collegati da lì smettono subito di ricevere risposte.
 *
 * @param {object} [dipendenze] sostituibili nei test
 * @param {typeof iscrivi} [dipendenze.segui] iscrizione agli aggiornamenti
 * @param {typeof api} [dipendenze.chiama] chiamata all'API
 * @param {typeof confermaOperazione} [dipendenze.conferma] dialog di conferma
 * @param {Document} [dipendenze.documento] pagina con la scheda
 */
export function initAssistentiBanco({
    segui = iscrivi, chiama = api, conferma = confermaOperazione, documento = globalThis.document
} = {}) {
    const byId = id => documento.getElementById(id);
    const pannello = byId('impostazioni-assistenti');
    if (!pannello) return undefined;
    const esito = byId('assistenti-esito');
    const letture = RUOLI_ASSISTENTI.map(([ruolo, suffisso]) => {
        const stato = byId(`stato-assistenti-${suffisso}`);
        return collegaLevaImpostazione({
            pannello,
            endpoint: `${BASE}/ruoli/${ruolo}`,
            nodi: { leva: byId(`leva-assistenti-${suffisso}`), riprova: byId(`riprova-assistenti-${suffisso}`), esito },
            accesa: ({ attivi }) => attivi,
            corpo: (attivi, versioneRecord) => ({ attivi, versioneRecord }),
            mostra: letta => {
                stato.textContent = descriviRuoloAssistenti(letta);
                stato.dataset.tono = letta.attivi ? 'ok' : '';
            },
            nascondi: () => { stato.textContent = ''; },
            segui
        });
    });
    collegaDomini({ pannello, byId, segui, chiama, conferma, documento });
    return Promise.all(letture);
}

/** Elenco dei domini ammessi, con «Aggiungi» e «Togli». Ogni risposta del server porta l'elenco aggiornato. */
function collegaDomini({ pannello, byId, segui, chiama, conferma, documento }) {
    const elenco = byId('domini-assistenti');
    const vuoto = byId('domini-assistenti-vuoto');
    const modulo = byId('modulo-dominio-assistenti');
    const esito = byId('domini-assistenti-esito');
    const riprova = byId('riprova-domini-assistenti');
    let turno = 0;

    const disegna = domini => {
        elenco.replaceChildren(...domini.map(riga));
        elenco.removeAttribute('aria-busy');
        vuoto.hidden = domini.length > 0;
        riprova.hidden = true;
    };
    const leggi = async ({ automatica = false } = {}) => {
        const mio = ++turno;
        if (!automatica) mostraEsito(esito, '');
        try {
            const domini = await chiama(`${BASE}/domini`, { condividi: false, sblocco: true, automatica });
            if (mio === turno) disegna(domini);
        } catch (causa) {
            if (mio !== turno || automatica) return;
            riprova.hidden = false;
            mostraEsito(esito, messaggioErrore(causa, { rete: 'Riprova a caricare i domini.' }), { errore: true });
        }
    };
    /** Una modifica: l'elenco che torna è quello in vigore; le letture partite prima non lo coprono più. */
    const modifica = async (url, opzioni, riuscita) => {
        const mio = ++turno;
        try {
            const domini = await chiama(url, { ...opzioni, sblocco: true });
            if (mio === turno) disegna(domini);
            mostraEsito(esito, riuscita);
            return true;
        } catch (causa) {
            if (causa?.campi?.dominio) mostraErroriForm(modulo, causa.campi);
            else mostraEsito(esito, messaggioErrore(causa, { rete: 'Riprova.' }), { errore: true });
            return false;
        }
    };

    modulo.addEventListener('submit', async evento => {
        evento.preventDefault();
        pulisciErroriForm(modulo);
        const campo = modulo.elements.namedItem('dominio');
        const invio = modulo.querySelector('button[type="submit"]');
        const dominio = campo.value.trim();
        if (!dominio) {
            mostraErroriForm(modulo, { dominio: 'Scrivi il dominio dell’assistente, per esempio assistente.example.' });
            return;
        }
        invio.disabled = true;
        try {
            if (await modifica(`${BASE}/domini`, { method: 'POST', body: { dominio } }, `${dominio} è ammesso.`)) {
                modulo.reset();
            }
        } finally {
            invio.disabled = false;
        }
    });

    elenco.addEventListener('click', async evento => {
        const pulsante = evento.target.closest?.('[data-togli-dominio]');
        if (!pulsante || pulsante.disabled) return;
        const host = pulsante.dataset.togliDominio;
        const togliere = await conferma({
            titolo: `Togliere ${host}?`,
            testo: 'Gli assistenti descritti su questo dominio non potranno più collegarsi; quelli già collegati smettono subito di ricevere risposte.',
            azione: 'Togli',
            pericolo: true
        });
        if (!togliere) return;
        pulsante.disabled = true;
        const tolto = await modifica(`${BASE}/domini/${encodeURIComponent(host)}`, { method: 'DELETE' },
            `${host} non è più ammesso.`);
        if (!tolto) pulsante.disabled = false;
    });
    riprova.addEventListener('click', () => void leggi());

    seguiImpostazioni(pannello, leggi, segui);
    return leggiAOgniApertura(pannello, leggi, documento);
}

function riga(dominio) {
    const voce = el('li', null, 'domini-riga');
    const testo = el('span', null, 'domini-testo');
    testo.append(el('strong', dominio.host), el('span', descriviDominio(dominio), 'picus-meta'));
    const togli = el('button', 'Togli', 'btn btn-ghost btn-ghost-danger btn-sm');
    togli.type = 'button';
    togli.dataset.togliDominio = dominio.host;
    togli.setAttribute('aria-label', `Togli ${dominio.host}`);
    voce.append(testo, togli);
    return voce;
}
