import { api } from './area-client.js';
import { caricaComuni } from './catalogo-condiviso.js';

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
        } catch {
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
 * Legge più dettagli con una richiesta per blocco di identificativi invece di una per elemento.
 * Restituisce gli elementi trovati per identificativo; se una lettura fallisce, restituisce null
 * e i chiamanti trattano l'esito come temporaneo.
 */
async function leggiInBlocco(leggi, percorso, ids, chiave) {
    const trovati = new Map();
    try {
        for (let inizio = 0; inizio < ids.length; inizio += MASSIMO_PER_LETTURA) {
            const blocco = ids.slice(inizio, inizio + MASSIMO_PER_LETTURA);
            const elementi = await leggi(percorso + '?ids=' + blocco.map(encodeURIComponent).join(','));
            for (const elemento of elementi) trovati.set(chiave(elemento), elemento);
        }
        return trovati;
    } catch {
        return null;
    }
}

export function creaLetturaAvvisi(leggi = api, caricaComuni = leggi === api ? caricaNomiComuni : creaCaricamentoComuni(leggi)) {
    const leggiAvvisi = condividi(() => leggi('/api/avvisi'));
    const contattiNoti = new Map();
    // Una richiesta annullata non cambia più: il suo dettaglio si legge una volta sola.
    const annullateNote = new Map();

    const disponibilita = condividi(async () => {
        const avvisi = await leggiAvvisi();
        const unici = new Map();
        for (const avviso of avvisi) {
            if (avviso.tipo === 'RICHIESTA_DISPONIBILITA' && avviso.contattoId && !unici.has(avviso.contattoId)) {
                unici.set(avviso.contattoId, avviso);
            }
        }
        for (const id of contattiNoti.keys()) {
            if (!unici.has(id)) contattiNoti.delete(id);
        }
        // Una risposta registrata è definitiva. Il polling rilegge i soli contatti ancora senza risposta.
        const daLeggere = [...unici.keys()].filter(id => contattiNoti.get(id)?.contatto.esito === 'IN_ATTESA' || !contattiNoti.has(id));
        const [letti, comuni] = await Promise.all([
            daLeggere.length
                ? leggiInBlocco(leggi, '/api/contatti-disponibilita', daLeggere, dettaglio => dettaglio.contatto.id)
                : new Map(),
            unici.size ? caricaComuni() : new Map()
        ]);
        const contatti = Array.from(unici, ([id, avviso]) => {
            const precedente = contattiNoti.get(id);
            if (!daLeggere.includes(id)) return { avviso, dettaglio: precedente };
            if (letti === null) {
                return precedente ? { avviso, dettaglio: precedente, errore: 'temporaneo' } : { avviso, errore: 'temporaneo' };
            }
            const dettaglio = letti.get(id);
            if (!dettaglio) {
                contattiNoti.delete(id);
                return { avviso, errore: 'inaccessibile' };
            }
            contattiNoti.set(id, dettaglio);
            return { avviso, dettaglio };
        });
        return {
            contatti, comuni,
            inAttesa: contatti.filter(({ dettaglio }) => contattoRispondibile(dettaglio)).length,
            incompleta: contatti.some(({ errore }) => errore === 'temporaneo')
        };
    });

    const annullamenti = condividi(async () => {
        const avvisi = (await leggiAvvisi()).filter(avviso => avviso.tipo === 'RICHIESTA_ANNULLATA')
            .sort((a, b) => Date.parse(b.registratoIl) - Date.parse(a.registratoIl));
        const daLeggere = [...new Set(avvisi.map(avviso => avviso.richiestaId))].filter(id => !annullateNote.has(id));
        const [letti, comuni] = await Promise.all([
            daLeggere.length
                ? leggiInBlocco(leggi, '/api/richieste', daLeggere, dettaglio => dettaglio.richiesta.id)
                : new Map(),
            avvisi.length ? caricaComuni() : new Map()
        ]);
        if (letti) {
            for (const id of daLeggere) if (letti.has(id)) annullateNote.set(id, letti.get(id));
        }
        const dettagli = avvisi.map(avviso => {
            const dettaglio = annullateNote.get(avviso.richiestaId);
            if (dettaglio) return { avviso, dettaglio };
            return { avviso, errore: letti === null ? 'temporaneo' : 'inaccessibile' };
        });
        return { avvisi: dettagli, comuni };
    });

    return { disponibilita, annullamenti };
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
