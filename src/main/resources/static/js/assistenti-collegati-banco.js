import { iscrivi } from './aggiornamenti.js';
import { api, CODICE_IMPOSTAZIONI_BLOCCATE } from './area-client.js';
import { el, pulsante } from './dom.js';
import { EVENTI, ascolta, pubblica } from './eventi-area.js';
import { messaggioErrore, mostraAttesa, mostraEsito } from './esiti-form.js';
import { dalGiorno, quandoAParole } from './formato-data.js';

const BASE = '/api/assistenti/impostazioni/collegamenti';
/** Chi non usa l'assistente da tanto si scollega da solo: entro questi giorni la riga lo mette in evidenza. */
export const GIORNI_PREAVVISO = 7;
/** Attesa dopo l'ultimo tasto prima di cercare. */
const ATTESA_RICERCA = 300;
const NOMI_RUOLI = Object.freeze({ BANCO: 'Banco', OPT: 'OPT', OPERATORE: 'Operatore' });

/** {@return i parametri della ricerca, senza quelli vuoti} */
export function parametriCollegati({ testo = '', ruolo = '', assistente = '' } = {}) {
    const parametri = new URLSearchParams();
    for (const [nome, valore] of Object.entries({ testo: testo.trim(), ruolo, assistente })) {
        if (valore) parametri.set(nome, valore);
    }
    return parametri;
}

/** {@return «3 assistenti collegati», «1 assistente collegato» o il testo dell'elenco vuoto} */
export function riepilogoCollegati(numero, filtrato = false) {
    if (!numero) return filtrato ? 'Nessun assistente collegato con questi filtri.' : 'Nessun assistente collegato.';
    return numero === 1 ? '1 assistente collegato' : `${numero} assistenti collegati`;
}

/** {@return se il collegamento si scollega da solo entro {@link GIORNI_PREAVVISO} giorni} */
export function scadeAPresto({ scadeIl }, adesso = Date.now()) {
    const scadenza = Date.parse(scadeIl ?? '');
    return Number.isFinite(scadenza) && scadenza - adesso <= GIORNI_PREAVVISO * 86_400_000;
}

/** {@return da quando c'è il collegamento: «dal 2 dicembre», «dall’8 dicembre», «collegato oggi alle 10:00»} */
export function collegatoDal(collegatoIl, adesso = Date.now()) {
    const detto = quandoAParole(collegatoIl, adesso);
    if (/^(oggi|ieri) /.test(detto)) return `collegato ${detto}`;
    return dalGiorno(detto.replace(/^(il |l’)/, ''));
}

function cella(classe, ...contenuto) {
    const nodo = el('td', null, classe);
    nodo.append(...contenuto);
    return nodo;
}

/**
 * Collega Logs › «Assistenti collegati» delle impostazioni del Banco: ricerca per account, filtri per ruolo e
 * assistente, una riga per collegamento con permessi, ultimo uso (in evidenza chi si sta per scollegare da solo),
 * «Operazioni» che apre il registro filtrato sull'account e «Scollega» con una seconda conferma nella riga.
 * Si legge ogni volta che la scheda diventa visibile e, in vista, a ogni voce nuova del registro.
 *
 * @param {object} [dipendenze] sostituibili nei test
 * @param {typeof iscrivi} [dipendenze.segui] iscrizione agli aggiornamenti
 * @param {typeof api} [dipendenze.chiama] chiamata all'API
 * @param {Document} [dipendenze.documento] pagina con la scheda
 * @param {() => number} [dipendenze.adesso] istante attuale, in millisecondi
 */
export function initAssistentiCollegatiBanco({
    segui = iscrivi, chiama = api, documento = globalThis.document, adesso = () => Date.now()
} = {}) {
    const byId = id => documento.getElementById(id);
    const pannello = byId('impostazioni-assistenti-collegati');
    const impostazioni = byId('impostazioni');
    if (!pannello) return undefined;
    const form = byId('collegati-filtri');
    const nodi = {
        riepilogo: byId('collegati-riepilogo'), tabella: byId('collegati-tabella'), righe: byId('collegati-righe'),
        problema: byId('collegati-problema'), esito: byId('collegati-esito')
    };
    const campo = nome => form.elements.namedItem(nome);
    const contenuto = pannello.closest?.('[data-impostazioni-contenuto]');
    /** Nomi degli assistenti visti, per sito: le scelte del filtro restano anche quando un filtro li nasconde. */
    const nomiAssistenti = new Map();
    let ultima = 0;
    let visibile = false;
    let timerRicerca = null;
    /** Seconde conferme e scollegamenti in corso: una rilettura automatica aspetta. */
    let occupato = 0;

    const filtri = () => ({ testo: campo('testo').value, ruolo: campo('ruolo').value, assistente: campo('assistente').value });
    const filtrato = () => Object.values(filtri()).some(valore => valore.trim());

    /** Scelte del filtro sull'assistente: quelle viste finora, con quella scelta anche se ora non compare. */
    const aggiornaAssistenti = ({ collegamenti = [], perAssistente = {} }) => {
        for (const { assistente } of collegamenti) {
            if (assistente?.host) nomiAssistenti.set(assistente.host, assistente.nome || assistente.host);
        }
        for (const host of Object.keys(perAssistente)) if (!nomiAssistenti.has(host)) nomiAssistenti.set(host, host);
        const scelta = campo('assistente');
        const scelto = scelta.value;
        const opzioni = [...nomiAssistenti].sort((a, b) => a[1].localeCompare(b[1], 'it'))
            .map(([host, nome]) => {
                const opzione = el('option', nome);
                opzione.value = host;
                return opzione;
            });
        const tutti = el('option', 'Tutti');
        tutti.value = '';
        scelta.replaceChildren(tutti, ...opzioni);
        scelta.value = scelto;
    };

    const rigaCollegamento = collegamento => {
        const riga = el('tr');
        riga.dataset.collegamento = collegamento.id;
        const chi = cella('chi', el('strong', collegamento.account?.nome ?? 'Account non trovato'),
            el('span', NOMI_RUOLI[collegamento.ruolo] ?? collegamento.ruolo ?? ''));
        const assistente = collegamento.assistente ?? {};
        const quale = cella('assistente', assistente.nome || assistente.host || 'Assistente',
            el('span', collegatoDal(collegamento.collegatoIl, adesso())));
        const permessi = cella('permessi', ...(collegamento.permessi ?? []).map(permesso => el('span', permesso, 'badge-stato')));
        const uso = collegamento.ultimoUsoIl ? quandoAParole(collegamento.ultimoUsoIl, adesso()) : 'mai usato';
        const ultimoUso = cella('uso');
        if (scadeAPresto(collegamento, adesso())) {
            ultimoUso.append(el('span', uso, 'uso-fermo'),
                el('span', `si scollega da solo ${quandoAParole(collegamento.scadeIl, adesso())}`, 'picus-meta'));
        } else {
            ultimoUso.append(uso);
        }
        const comandi = el('span', null, 'comandi');
        const nomeAccount = collegamento.account?.nome ?? 'l’account';
        const operazioni = pulsante('Operazioni', () => apriRegistro(collegamento.account), 'btn btn-ghost btn-sm');
        operazioni.setAttribute('aria-label', `Operazioni di ${nomeAccount}`);
        operazioni.disabled = !collegamento.account?.id;
        const scollega = pulsante('Scollega', () => scollegaInDuePassi(collegamento, riga, scollega),
            'btn btn-ghost btn-ghost-danger btn-sm');
        scollega.setAttribute('aria-label', `Scollega ${assistente.nome || assistente.host || 'l’assistente'} di ${nomeAccount}`);
        comandi.append(operazioni, scollega);
        riga.append(chi, quale, permessi, ultimoUso, cella('comandi-cella', comandi));
        return riga;
    };

    /** «Operazioni»: il registro filtrato sull'account, nella sua scheda. */
    const apriRegistro = account => {
        if (!account?.id) return;
        pubblica(EVENTI.REGISTRO_ACCOUNT, { id: account.id, nome: account.nome }, documento);
        byId('impostazioni-tab-registro')?.click();
    };

    /** Il primo clic chiede conferma nella riga stessa; il secondo scollega. */
    const scollegaInDuePassi = async (collegamento, riga, scollega) => {
        if (scollega.disabled) return;
        const etichetta = scollega.getAttribute('aria-label');
        if (!scollega.hasAttribute('data-pronto')) {
            occupato += 1;
            scollega.setAttribute('data-pronto', '');
            scollega.textContent = 'Conferma: scollega';
            scollega.setAttribute('aria-label', `Conferma: ${etichetta.charAt(0).toLowerCase()}${etichetta.slice(1)}`);
            return;
        }
        scollega.disabled = true;
        try {
            await chiama(`${BASE}/${encodeURIComponent(collegamento.id)}`, { method: 'DELETE', sblocco: true });
            riga.dataset.scollegato = '';
            const comandi = riga.querySelector('.comandi');
            comandi.replaceChildren(el('span', 'Scollegato adesso', 'picus-meta'));
            mostraEsito(nodi.esito, '');
            nodi.riepilogo.focus?.();
        } catch (causa) {
            scollega.disabled = false;
            mostraEsito(nodi.esito, messaggioErrore(causa, { rete: 'Riprova a scollegarlo.' }),
                { errore: true, mostraLogin: causa?.stato === 401 });
        } finally {
            occupato = Math.max(0, occupato - 1);
        }
    };

    /** Il riepilogo esce dall'attesa con un testo semplice: il conteggio non è una conferma. */
    const scriviRiepilogo = testo => {
        nodi.riepilogo.removeAttribute('aria-busy');
        nodi.riepilogo.textContent = testo;
    };
    const inAttesa = () => nodi.riepilogo.getAttribute('aria-busy') === 'true';

    const mostra = letti => {
        const collegamenti = letti.collegamenti ?? [];
        aggiornaAssistenti(letti);
        nodi.righe.replaceChildren(...collegamenti.map(rigaCollegamento));
        nodi.tabella.hidden = collegamenti.length === 0;
        nodi.problema.hidden = true;
        scriviRiepilogo(riepilogoCollegati(collegamenti.length, filtrato()));
        occupato = 0;
    };

    const mostraProblema = errore => {
        const messaggio = el('p', messaggioErrore(errore, { rete: 'Riprova a caricare gli assistenti collegati.' }), 'picus-esito picus-errore');
        messaggio.setAttribute('role', 'alert');
        nodi.problema.replaceChildren(messaggio, pulsante('Riprova', () => carica(), 'btn btn-secondary btn-sm'));
        nodi.problema.hidden = false;
        nodi.tabella.hidden = true;
        scriviRiepilogo('');
    };

    /** Legge con i filtri scelti; vale solo l'ultima lettura partita. */
    async function carica({ automatica = false } = {}) {
        if (automatica && occupato) return;
        const numero = ++ultima;
        if (!automatica && nodi.tabella.hidden) mostraAttesa(nodi.riepilogo, 'Caricamento degli assistenti collegati');
        try {
            const parametri = parametriCollegati(filtri()).toString();
            const letti = await chiama(BASE + (parametri ? `?${parametri}` : ''), { condividi: false, sblocco: true, automatica });
            if (numero === ultima) mostra(letti);
        } catch (errore) {
            if (errore?.codice === CODICE_IMPOSTAZIONI_BLOCCATE) visibile = false;
            // Una lettura automatica che fallisce mentre si aspetta la prima mostra il problema: l'attesa non resta aperta.
            if (numero === ultima && (!automatica || inAttesa())) mostraProblema(errore);
        }
    }

    form.addEventListener('submit', evento => {
        evento.preventDefault();
        return carica();
    });
    form.addEventListener('change', evento => {
        if (evento.target?.name === 'testo') return undefined;
        clearTimeout(timerRicerca);
        return carica();
    });
    campo('testo').addEventListener('input', () => {
        clearTimeout(timerRicerca);
        timerRicerca = setTimeout(() => void carica(), ATTESA_RICERCA);
    });

    const visibileOra = () => !impostazioni?.hidden && !contenuto?.hidden && !pannello.hidden;
    const caricaSeAppenaVisibile = () => {
        const ora = visibileOra();
        const appena = ora && !visibile;
        visibile = ora;
        return appena ? carica() : undefined;
    };
    for (const evento of [EVENTI.SEZIONE_MOSTRATA, EVENTI.SCHEDA_MOSTRATA]) ascolta(evento, caricaSeAppenaVisibile, { documento });
    ascolta(EVENTI.IMPOSTAZIONI_SBLOCCATE, () => {
        visibile = visibileOra();
        return visibile ? carica() : undefined;
    }, { documento });
    // «vedi chi» nella scheda Assistenti AI: la scheda si apre filtrata sul ruolo.
    ascolta(EVENTI.ASSISTENTI_COLLEGATI_RUOLO, dettaglio => {
        if (!dettaglio?.ruolo) return undefined;
        campo('testo').value = '';
        campo('assistente').value = '';
        campo('ruolo').value = dettaglio.ruolo;
        return visibileOra() && visibile ? carica() : undefined;
    }, { documento });
    // Ogni collegamento e ogni scollegamento lasciano una voce nel registro.
    segui('registro', ({ automatica } = {}) => {
        visibile = visibile && visibileOra();
        return visibile ? carica({ automatica }) : undefined;
    });
    return caricaSeAppenaVisibile();
}
