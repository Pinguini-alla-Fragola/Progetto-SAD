import { api } from './area-client.js';
import { caricaComuni } from './catalogo-condiviso.js';
import { el } from './dom.js';
import { formattaDataOra } from './formato-data.js';
import { registraErrore } from './registro-errori.js';

function condividi(leggi) {
    let inCorso;
    return () => {
        inCorso ??= leggi().finally(() => { inCorso = null; });
        return inCorso;
    };
}

function creaCaricamentoComuni(leggi, leggiElenco = () => leggi('/api/catalogo/comuni')) {
    let nomi;
    return condividi(async () => {
        if (nomi) return nomi;
        try {
            const comuni = await leggiElenco();
            nomi = new Map(comuni.filter(comune => comune.nome).map(comune => [comune.codice, comune.nome]));
            return nomi;
        } catch (causa) {
            registraErrore('Nomi dei comuni non disponibili', causa);
            return new Map();
        }
    });
}

export const caricaNomiComuni = creaCaricamentoComuni(api, () => caricaComuni());

export function nomeComune(codice, comuni) {
    return comuni.get(codice) || (codice ? 'Codice comune ' + codice : 'Comune non disponibile');
}

export function contattoRispondibile(dettaglio) {
    return dettaglio?.contatto.esito === 'IN_ATTESA' && dettaglio.rispondibile !== false;
}

/** Massimo di identificativi per lettura in blocco, allineato al limite del server. */
const MASSIMO_PER_LETTURA = 200;

/**
 * Legge più dettagli con una richiesta per blocco di identificativi invece di una per elemento. Un blocco che
 * fallisce non scarta quelli già letti: i suoi identificativi finiscono tra i falliti e i chiamanti li trattano
 * come temporaneamente non disponibili.
 *
 * @returns {Promise<{trovati: Map<string, object>, falliti: Set<string>}>}
 */
async function leggiInBlocco(leggi, percorso, ids, chiave) {
    const trovati = new Map();
    const falliti = new Set();
    for (let inizio = 0; inizio < ids.length; inizio += MASSIMO_PER_LETTURA) {
        const blocco = ids.slice(inizio, inizio + MASSIMO_PER_LETTURA);
        try {
            const elementi = await leggi(percorso + '?ids=' + blocco.map(encodeURIComponent).join(','));
            for (const elemento of elementi) trovati.set(chiave(elemento), elemento);
        } catch (causa) {
            registraErrore('Lettura in blocco non riuscita: ' + percorso, causa);
            for (const id of blocco) falliti.add(id);
        }
    }
    return { trovati, falliti };
}

const NESSUNA_LETTURA = Object.freeze({ trovati: new Map(), falliti: new Set() });

/**
 * Un contatto si rilegge finché può ancora cambiare: senza risposta, oppure «Disponibile» e non ancora assegnato,
 * perché il Banco può assegnare la pratica dopo la risposta. «Non disponibile», il ritiro e l'assegnazione sono
 * definitivi: l'erogatore assegnato a una pratica non cambia più.
 */
function daRileggere(dettaglio) {
    const esito = dettaglio?.contatto.esito;
    return !dettaglio || esito === 'IN_ATTESA' || (esito === 'DISPONIBILE' && !dettaglio.assegnato);
}

export function creaLetturaAvvisi(leggi = api, caricaComuni = leggi === api ? caricaNomiComuni : creaCaricamentoComuni(leggi)) {
    const leggiAvvisi = condividi(() => leggi('/api/avvisi'));
    const contattiNoti = new Map();

    const disponibilita = condividi(async () => {
        const avvisi = await leggiAvvisi();
        const unici = new Map();
        const ritiri = new Map();
        const tardive = new Map();
        for (const avviso of avvisi) {
            if (avviso.tipo === 'RICHIESTA_DISPONIBILITA' && avviso.contattoId && !unici.has(avviso.contattoId)) {
                unici.set(avviso.contattoId, avviso);
            }
            if (avviso.tipo === 'CONTATTO_RITIRATO' && avviso.contattoId) ritiri.set(avviso.contattoId, avviso);
            if (avviso.tipo === 'RISPOSTA_TARDIVA' && avviso.contattoId) tardive.set(avviso.contattoId, avviso);
        }
        for (const id of contattiNoti.keys()) {
            if (!unici.has(id)) contattiNoti.delete(id);
        }
        const daLeggere = [...unici.keys()].filter(id => daRileggere(contattiNoti.get(id)));
        const [letti, comuni] = await Promise.all([
            daLeggere.length
                ? leggiInBlocco(leggi, '/api/contatti-disponibilita', daLeggere, dettaglio => dettaglio.contatto.id)
                : NESSUNA_LETTURA,
            unici.size ? caricaComuni() : new Map()
        ]);
        const contatti = Array.from(unici, ([id, avviso]) => {
            const precedente = contattiNoti.get(id);
            // Il ritiro accompagna il contatto ritirato dal Banco o chiuso dall'annullamento della richiesta;
            // la risposta tardiva, se c'è, ricorda che quella risposta è stata respinta.
            const conRitiro = voce => {
                const conAvviso = ritiri.has(id) ? { ...voce, ritiro: ritiri.get(id) } : voce;
                return tardive.has(id) ? { ...conAvviso, tardiva: tardive.get(id) } : conAvviso;
            };
            if (!daLeggere.includes(id)) return conRitiro({ avviso, dettaglio: precedente });
            if (letti.falliti.has(id)) {
                return conRitiro(precedente ? { avviso, dettaglio: precedente, errore: 'temporaneo' } : { avviso, errore: 'temporaneo' });
            }
            const dettaglio = letti.trovati.get(id);
            if (!dettaglio) {
                contattiNoti.delete(id);
                return { avviso, errore: 'inaccessibile' };
            }
            contattiNoti.set(id, dettaglio);
            return conRitiro({ avviso, dettaglio });
        });
        return {
            contatti, comuni,
            inAttesa: contatti.filter(({ dettaglio }) => contattoRispondibile(dettaglio)).length,
            incompleta: contatti.some(({ errore }) => errore === 'temporaneo')
        };
    });

    return { disponibilita };
}

export function avviaPollingDisponibilita(aggiorna, documento = document) {
    const quandoVisibile = () => {
        if (documento.visibilityState === 'visible') aggiorna();
    };
    documento.addEventListener('visibilitychange', quandoVisibile);
    documento.defaultView?.addEventListener('pageshow', evento => {
        if (evento.persisted) quandoVisibile();
    });
    setInterval(quandoVisibile, 30000);
    quandoVisibile();
}

export function mostraContatoreDisponibilita(badge, stato, totale) {
    const numero = totale ? String(totale) : '';
    const testo = totale === 1 ? '1 richiesta di disponibilità in attesa'
        : totale > 1 ? totale + ' richieste di disponibilità in attesa'
            : 'Nessuna richiesta di disponibilità in attesa';
    badge.hidden = !totale;
    if (badge.textContent !== numero) badge.textContent = numero;
    if (stato.textContent !== testo) stato.textContent = testo;
}

let letturaDashboard;

/** Lettura condivisa dalla dashboard: il polling e l'aggiornamento manuale delle disponibilità leggono /api/avvisi una volta sola. */
export function letturaAvvisiDashboard() {
    letturaDashboard ??= creaLetturaAvvisi();
    return letturaDashboard;
}

export function oraAvviso(avviso) {
    const orario = el('time', formattaDataOra(avviso.registratoIl), 'picus-meta');
    orario.dateTime = avviso.registratoIl;
    return orario;
}
