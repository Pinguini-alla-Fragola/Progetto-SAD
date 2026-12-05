import { api } from './area-client.js';
import { renderList, listRow } from './list-view.js';
import { aggiornaOptOfferteBanco } from './offerte-opt.js';
import { confermaOperazione } from './conferma.js';

const RUOLI_ACCOUNT = { OPT: 'OPT', OPERATORE: 'Operatore' };
const TIPOLOGIE_OPERATORE = { INTERNO_BANCO: 'Interno del Banco', ESTERNO_PAGATO_BANCO: 'Esterno pagato dal Banco' };
const STATI_ACCOUNT = { ATTIVO: 'Attivo', IN_ATTESA_DI_ATTIVAZIONE: 'In attesa di attivazione', REVOCATO: 'Revocato' };
const OPZIONI_ACCOUNT = {
    searchLabel: 'Cerca account',
    placeholder: 'Nome, codice o email',
    countLabels: ['account', 'account'],
    filters: [{ key: 'ruolo', label: 'Ruolo', labels: RUOLI_ACCOUNT }, { key: 'stato', label: 'Stato', labels: STATI_ACCOUNT }],
    columns: ['Account', 'Email', 'Comune', 'Stato', ''],
    empty: 'Nessun account registrato.'
};
const SELETTORE_REVOCA = 'button[data-revoca-opt], button[data-revoca-operatore]';

const riferimentoLeggibile = ({ ruolo, riferimento }) =>
    ruolo === 'OPT' ? riferimento : TIPOLOGIE_OPERATORE[riferimento] ?? riferimento;

/** Dati del dialog di conferma: chi perde l'accesso e cosa resta consultabile. */
function confermaRevoca(dati, operatore) {
    return {
        titolo: operatore ? 'Revocare l’accesso all’operatore?' : 'Revocare l’accesso all’organizzazione?',
        richiesta: [dati.nome, riferimentoLeggibile(dati), dati.email].filter(Boolean).join(' · '),
        testo: operatore
            ? 'L’operatore non potrà più accedere, ma le schede già inviate resteranno consultabili.'
            : 'L’organizzazione non potrà più accedere, ma i dati già registrati resteranno consultabili.',
        azione: 'Revoca accesso',
        pericolo: true
    };
}

/**
 * Esito di un'azione mostrato sotto la riga che l'ha avviata, così resta accanto al comando anche su mobile.
 * Il nodo è una regione di stato: le tecnologie assistive annunciano attesa, riuscita ed errore.
 */
function esitoDellaRiga(riga) {
    let esito = riga.querySelector('[data-esito-account]');
    if (!esito) {
        esito = document.createElement('p');
        esito.className = 'account-esito';
        esito.setAttribute('role', 'status');
        esito.setAttribute('data-esito-account', '');
        riga.append(esito);
    }
    return esito;
}

/**
 * Collega la rubrica Account del Banco mantenendo allineato lo stato delle revoche e dei reinvii
 * anche quando un refresh HTML sostituisce i nodi della lista o termina con ritardo.
 */
export function collegaElencoAccountBanco(
    utenti,
    {
        conferma = confermaOperazione,
        caricaHtmlDashboard = async () => {
            const res = await fetch('/banco/dashboard/account', { headers: { Accept: 'text/html' } });
            if (!res.ok || res.redirected) {
                throw new Error('Impossibile aggiornare l’elenco account');
            }
            return res.text();
        },
        aggiornaOfferte = () => aggiornaOptOfferteBanco()
    } = {}
) {
    if (!utenti) return async () => {};

    let righeUtenti = Array.from(utenti.children);
    let progressivoRefresh = 0;
    let idProfilo = null;
    let vistaAccount;
    const revocheInCorso = new Set();
    const revocheConfermate = new Set();
    const reinviiInCorso = new Set();
    // Ultimo esito per account: sopravvive ai refresh che sostituiscono le righe.
    const esitiAccount = new Map();

    const trovaRigaPerId = id => righeUtenti.find(r => r.dataset?.id === id) ?? null;
    const dettaglio = document.getElementById('account-dettaglio');
    const campoProfilo = campo => dettaglio.querySelector(`[data-account-${campo}]`);
    const occupato = id => revocheInCorso.has(id) || reinviiInCorso.has(id) || revocheConfermate.has(id);

    const mostraProfilo = riga => {
        const { nome, ruolo, email, comune, stato } = riga.dataset;
        const valori = { nome, ruolo: RUOLI_ACCOUNT[ruolo], email, comune, stato: STATI_ACCOUNT[stato],
            riferimento: riferimentoLeggibile(riga.dataset) };
        for (const [campo, valore] of Object.entries(valori)) campoProfilo(campo).textContent = valore || '—';
        campoProfilo('riferimento-label').textContent = ruolo === 'OPT' ? 'Codice struttura' : 'Tipologia';
        campoProfilo('modifica-email').hidden = ruolo !== 'OPT';
        campoProfilo('riattiva').hidden = stato !== 'REVOCATO';
        campoProfilo('azioni').hidden = ruolo !== 'OPT' && stato !== 'REVOCATO';
    };

    // Il pannello si chiude anche toccando lo sfondo: un clic fuori dal suo riquadro arriva al dialog stesso.
    dettaglio?.addEventListener('click', event => {
        if (event.target !== dettaglio) return;
        const r = dettaglio.getBoundingClientRect();
        const dentro = event.clientX >= r.left && event.clientX <= r.right && event.clientY >= r.top && event.clientY <= r.bottom;
        if (!dentro) dettaglio.close();
    });

    dettaglio?.addEventListener('close', () => {
        const riga = trovaRigaPerId(idProfilo);
        const ritorno = riga && !riga.hidden ? riga.querySelector('button[data-dettaglio-account]') : null;
        idProfilo = null;
        const ricerca = vistaAccount?.tools.hidden ? null : vistaAccount?.search;
        (ritorno ?? ricerca ?? document.getElementById('account-titolo'))?.focus();
    });

    const mostraEsitoRiga = riga => {
        const esito = esitiAccount.get(riga.dataset.id);
        if (!esito && !riga.querySelector('[data-esito-account]')) return;
        const nodo = esitoDellaRiga(riga);
        nodo.dataset.esito = esito?.tipo ?? '';
        nodo.textContent = esito?.testo ?? '';
    };

    const segnaRevocata = riga => {
        riga.dataset.stato = 'REVOCATO';
        const statoLabel = riga.querySelector('.status-label');
        if (statoLabel) statoLabel.textContent = 'Revocato';
        riga.querySelector('button[data-reinvia-invito]')?.remove();
        const btnRevoca = riga.querySelector(SELETTORE_REVOCA);
        if (btnRevoca) {
            btnRevoca.textContent = 'Revocato';
            btnRevoca.disabled = true;
            btnRevoca.hidden = true;
        }
    };

    const sincronizzaRiga = riga => {
        const id = riga?.dataset?.id;
        if (!id) return;
        if (riga.dataset.stato === 'REVOCATO' || revocheConfermate.has(id)) {
            segnaRevocata(riga);
        } else {
            const btnRevoca = riga.querySelector(SELETTORE_REVOCA);
            const btnInvito = riga.querySelector('button[data-reinvia-invito]');
            if (btnRevoca) btnRevoca.disabled = revocheInCorso.has(id);
            if (btnInvito) btnInvito.disabled = revocheInCorso.has(id) || reinviiInCorso.has(id);
        }
        mostraEsitoRiga(riga);
    };

    const sincronizzaAccount = id => {
        const riga = trovaRigaPerId(id);
        if (riga) sincronizzaRiga(riga);
    };

    const impostaEsito = (id, tipo, testo) => {
        esitiAccount.set(id, { tipo, testo });
        sincronizzaAccount(id);
    };

    // Una nuova azione toglie le conferme riuscite delle altre righe: restano solo errori e operazioni in corso.
    const avviaAzione = (id, testo) => {
        for (const [altro, esito] of esitiAccount) {
            if (altro === id || esito.tipo !== 'ok') continue;
            esitiAccount.delete(altro);
            sincronizzaAccount(altro);
        }
        impostaEsito(id, 'attesa', testo);
    };

    const aggiornaLista = () => {
        for (const riga of righeUtenti) {
            sincronizzaRiga(riga);
            const { nome, riferimento, email, comune, ruolo, stato } = riga.dataset;
            listRow(riga, {
                text: [nome, riferimento, email, comune, RUOLI_ACCOUNT[ruolo], STATI_ACCOUNT[stato]].filter(Boolean).join(' '),
                filters: { ruolo, stato }
            });
        }
        vistaAccount = renderList(utenti, righeUtenti, OPZIONI_ACCOUNT);
        if (dettaglio?.open) {
            const riga = trovaRigaPerId(idProfilo);
            if (riga) mostraProfilo(riga);
            else dettaglio.close();
        }
    };

    const aggiornaAccountBanco = async () => {
        const richiesta = ++progressivoRefresh;
        const html = await caricaHtmlDashboard();
        if (richiesta !== progressivoRefresh) return;
        const parsed = new DOMParser().parseFromString(html, 'text/html');
        const nuovoElenco = parsed.getElementById('account');
        if (!nuovoElenco) return;
        righeUtenti = Array.from(nuovoElenco.children).map(riga => document.importNode(riga, true));
        aggiornaLista();
        await Promise.resolve(aggiornaOfferte?.()).catch(() => {});
    };

    const apriDettaglio = riga => {
        if (!dettaglio || !riga?.dataset?.id || dettaglio.open) return;
        idProfilo = riga.dataset.id;
        mostraProfilo(riga);
        dettaglio.showModal();
        campoProfilo('nome').focus();
    };

    const reinviaInvito = async riga => {
        const id = riga.dataset.id;
        if (occupato(id)) return;
        reinviiInCorso.add(id);
        avviaAzione(id, 'Invio del nuovo link di attivazione in corso…');
        try {
            const risorsa = riga.dataset.ruolo === 'OPERATORE' ? 'operatori' : 'opt';
            const risultato = await api(`/api/${risorsa}/${encodeURIComponent(id)}/reinvia-invito`, { method: 'POST' });
            const destinatario = riga.dataset.email || riga.dataset.nome || 'l’account';
            reinviiInCorso.delete(id);
            impostaEsito(id, 'ok', risultato?.messaggio || `Invito reinviato a ${destinatario}.`);
        } catch (causa) {
            reinviiInCorso.delete(id);
            impostaEsito(id, 'errore', causa?.messaggioServer || causa?.message || 'Impossibile reinviare l’invito. Riprova.');
        }
    };

    // Se il pulsante Revoca sparisce mentre ha il focus, il focus passa al nome dell'account sulla stessa riga.
    const conservaFocus = id => {
        const attivo = document.activeElement;
        if (attivo && attivo !== document.body && !attivo.hidden) return;
        trovaRigaPerId(id)?.querySelector('button[data-dettaglio-account]')?.focus();
    };

    const revocaAccount = async (button, riga) => {
        const id = riga.dataset.id;
        if (occupato(id)) return;
        const operatore = button.hasAttribute('data-revoca-operatore');
        if (!await conferma(confermaRevoca(riga.dataset, operatore))) return;
        if (occupato(id)) return;

        revocheInCorso.add(id);
        avviaAzione(id, 'Revoca dell’accesso in corso…');
        try {
            const risultato = await api(`/api/${operatore ? 'operatori' : 'opt'}/${encodeURIComponent(id)}/revoca`, { method: 'POST' });
            revocheInCorso.delete(id);
            revocheConfermate.add(id);
            esitiAccount.set(id, { tipo: 'ok', testo: risultato?.messaggio || 'Accesso revocato.' });
            aggiornaLista();
            conservaFocus(id);
            await Promise.resolve(aggiornaOfferte?.()).catch(() => {});
        } catch (causa) {
            revocheInCorso.delete(id);
            impostaEsito(id, 'errore', causa?.messaggioServer || causa?.message || 'Impossibile completare la revoca. Riprova.');
        }
    };

    utenti.addEventListener('click', event => {
        const azione = event.target.closest(`button[data-dettaglio-account], button[data-reinvia-invito], ${SELETTORE_REVOCA}`);
        if (!azione || azione.disabled) return;
        const riga = azione.closest('.account-row');
        if (!riga?.dataset?.id) return;
        if (azione.hasAttribute('data-dettaglio-account')) return apriDettaglio(riga);
        if (azione.hasAttribute('data-reinvia-invito')) return reinviaInvito(riga);
        return revocaAccount(azione, riga);
    });

    aggiornaLista();
    return aggiornaAccountBanco;
}
