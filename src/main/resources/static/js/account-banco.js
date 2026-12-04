import { api } from './area-client.js';
import { ElencoPaginato } from './elenco-paginato.js';
import { aggiornaOptOfferteBanco } from './offerte-opt.js';

const RUOLI_ACCOUNT = { OPT: 'OPT', OPERATORE: 'Operatore' };
const TIPOLOGIE_OPERATORE = { INTERNO_BANCO: 'Interno del Banco', ESTERNO_PAGATO_BANCO: 'Esterno pagato dal Banco' };
const STATI_ACCOUNT = { ATTIVO: 'Attivo', IN_ATTESA_DI_ATTIVAZIONE: 'In attesa di attivazione', REVOCATO: 'Revocato' };
/** Attributi con cui il server scrive nell'elenco i conteggi per stato di tutti gli account, per la panoramica. */
const CONTEGGI_ACCOUNT = ['accountAttivo', 'accountInAttesaDiAttivazione', 'accountRevocato'];

/** Legge pagina, dimensione e totale scritti dal server sull'elenco, con le sue righe. */
function paginaAccount(elenco, righe) {
    const numero = (valore, predefinito) => Number.isFinite(Number(valore)) && valore !== '' && valore != null ? Number(valore) : predefinito;
    return {
        righe,
        pagina: numero(elenco.dataset?.pagina, 0),
        dimensione: numero(elenco.dataset?.dimensione, Math.max(righe.length, 1)),
        totale: numero(elenco.dataset?.totale, righe.length)
    };
}

/**
 * Collega la rubrica Account del Banco mantenendo allineato lo stato delle revoche e dei reinvii
 * anche quando un refresh HTML sostituisce i nodi della lista o termina con ritardo.
 */
export function collegaElencoAccountBanco(
    utenti,
    {
        esitoEl = null,
        conferma = messaggio => window.confirm(messaggio),
        caricaHtmlDashboard = async (parametri = new URLSearchParams()) => {
            const res = await fetch('/banco/dashboard/account?' + parametri, { headers: { Accept: 'text/html' } });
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
    let idProfilo = null;
    const revocheInCorso = new Set();
    const revocheConfermate = new Set();
    const reinviiInCorso = new Set();

    const trovaRigaPerId = id => righeUtenti.find(r => r.dataset?.id === id) ?? null;
    const dettaglio = document.getElementById('account-dettaglio');
    const campoProfilo = campo => dettaglio.querySelector(`[data-account-${campo}]`);

    const mostraProfilo = riga => {
        const { nome, ruolo, riferimento, email, comune, stato } = riga.dataset;
        const valori = { nome, ruolo: RUOLI_ACCOUNT[ruolo], email, comune, stato: STATI_ACCOUNT[stato],
            riferimento: ruolo === 'OPT' ? riferimento : TIPOLOGIE_OPERATORE[riferimento] ?? riferimento };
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
        const ricerca = elenco.strumenti.hidden ? null : elenco.ricerca;
        (ritorno ?? ricerca ?? document.getElementById('account-titolo'))?.focus();
    });

    const sincronizzaRiga = riga => {
        const id = riga?.dataset?.id;
        if (!id) return;
        const btnRevoca = riga.querySelector('button[data-revoca-opt], button[data-revoca-operatore]');
        const btnInvito = riga.querySelector('button[data-reinvia-invito]');

        if (riga.dataset.stato === 'REVOCATO' || revocheConfermate.has(id)) {
            riga.dataset.stato = 'REVOCATO';
            const statoLabel = riga.querySelector('.status-label');
            if (statoLabel) statoLabel.textContent = 'Revocato';
            if (btnInvito) btnInvito.remove();
            if (btnRevoca) {
                btnRevoca.textContent = 'Revocato';
                btnRevoca.disabled = true;
                btnRevoca.hidden = true;
            }
            return;
        }
        if (btnRevoca) {
            btnRevoca.disabled = revocheInCorso.has(id);
        }
        if (btnInvito) {
            btnInvito.disabled = revocheInCorso.has(id) || reinviiInCorso.has(id);
        }
    };

    /** Allinea le righe della pagina mostrata a revoche e reinvii in corso e al profilo aperto. */
    const aggiornaLista = () => {
        for (const riga of righeUtenti) sincronizzaRiga(riga);
        if (dettaglio?.open) {
            const riga = trovaRigaPerId(idProfilo);
            if (riga) mostraProfilo(riga);
            else dettaglio.close();
        }
    };

    const elenco = new ElencoPaginato(utenti, {
        leggi: async parametri => {
            const html = await caricaHtmlDashboard(parametri);
            const nuovoElenco = new DOMParser().parseFromString(html, 'text/html').getElementById('account');
            if (!nuovoElenco) throw new Error('Impossibile aggiornare l’elenco account');
            const righe = Array.from(nuovoElenco.children).map(riga => document.importNode(riga, true));
            const conteggi = Object.fromEntries(CONTEGGI_ACCOUNT
                .filter(chiave => nuovoElenco.dataset[chiave] != null)
                .map(chiave => [chiave, nuovoElenco.dataset[chiave]]));
            return { ...paginaAccount(nuovoElenco, righe), conteggi };
        },
        // Righe e conteggi cambiano solo con la pagina mostrata: una risposta superata non li tocca.
        primaDiMostrare: ({ righe, conteggi = {} }) => {
            Object.assign(utenti.dataset, conteggi);
            righeUtenti = righe;
            aggiornaLista();
        },
        cercaEtichetta: 'Cerca account',
        segnaposto: 'Nome, codice, email o comune',
        filtri: [{ chiave: 'ruolo', etichetta: 'Ruolo', voci: Object.entries(RUOLI_ACCOUNT) },
            { chiave: 'stato', etichetta: 'Stato', voci: Object.entries(STATI_ACCOUNT) }],
        colonne: ['Account', 'Email', 'Comune', 'Stato', ''],
        nomi: ['account', 'account'],
        vuoto: 'Nessun account registrato.'
    });

    /** Ricarica la pagina mostrata con la ricerca attuale, poi l'elenco delle OPT nelle offerte. */
    const aggiornaAccountBanco = async () => {
        await elenco.carica();
        await Promise.resolve(aggiornaOfferte?.()).catch(() => {});
    };

    utenti.addEventListener('click', async event => {
        const apriDettaglio = event.target.closest('button[data-dettaglio-account]');
        if (apriDettaglio && dettaglio) {
            const riga = apriDettaglio.closest('.account-row');
            if (!riga?.dataset?.id || dettaglio.open) return;
            idProfilo = riga.dataset.id;
            mostraProfilo(riga);
            dettaglio.showModal();
            campoProfilo('nome').focus();
            return;
        }

        const btnReinvia = event.target.closest('button[data-reinvia-invito]');
        if (btnReinvia && !btnReinvia.disabled) {
            const riga = btnReinvia.closest('.account-row');
            const id = riga?.dataset?.id;
            const nome = riga?.dataset?.nome || 'questa organizzazione';
            const email = riga?.dataset?.email || '';
            if (!id || reinviiInCorso.has(id) || revocheInCorso.has(id) || revocheConfermate.has(id)) return;

            reinviiInCorso.add(id);
            sincronizzaRiga(trovaRigaPerId(id) ?? riga);
            if (esitoEl) esitoEl.textContent = '';
            try {
                const risorsa = riga.dataset.ruolo === 'OPERATORE' ? 'operatori' : 'opt';
                const risultato = await api(`/api/${risorsa}/${encodeURIComponent(id)}/reinvia-invito`, { method: 'POST' });
                if (esitoEl) esitoEl.textContent = risultato?.messaggio || `Invito reinviato a ${email || nome}.`;
            } catch (causa) {
                if (esitoEl) {
                    esitoEl.textContent = causa?.messaggioServer || causa?.message || 'Impossibile reinviare l\'invito. Riprova.';
                }
            } finally {
                reinviiInCorso.delete(id);
                const corrente = trovaRigaPerId(id);
                if (corrente) sincronizzaRiga(corrente);
            }
            return;
        }

        const button = event.target.closest('button[data-revoca-opt], button[data-revoca-operatore]');
        if (!button || button.disabled) return;
        const isOperatore = button.hasAttribute('data-revoca-operatore');
        const riga = button.closest('.account-row');
        const id = riga?.dataset?.id;
        if (!id || revocheInCorso.has(id) || revocheConfermate.has(id)) return;

        const nome = riga.dataset.nome || (isOperatore ? 'questo operatore' : 'questa organizzazione');
        const riferimento = riga.dataset.riferimento;
        const email = riga.dataset.email;
        const dettagli = [riferimento, email].filter(Boolean).join(' · ');
        const etichettaUnivoca = dettagli ? `${nome} (${dettagli})` : nome;

        const messaggioConferma = isOperatore
            ? `Confermi la revoca dell'accesso per l'operatore "${etichettaUnivoca}"?\nL'operatore non potrà più accedere, ma le schede già inviate resteranno consultabili.`
            : `Confermi la revoca dell'accesso per "${etichettaUnivoca}"?\nL'organizzazione non potrà più accedere, ma i dati già registrati resteranno consultabili.`;

        if (!conferma(messaggioConferma)) {
            return;
        }

        const endpoint = isOperatore
            ? `/api/operatori/${encodeURIComponent(id)}/revoca`
            : `/api/opt/${encodeURIComponent(id)}/revoca`;

        revocheInCorso.add(id);
        sincronizzaRiga(trovaRigaPerId(id) ?? riga);
        if (esitoEl) esitoEl.textContent = '';
        try {
            const risultato = await api(endpoint, { method: 'POST' });
            revocheInCorso.delete(id);
            revocheConfermate.add(id);
            aggiornaLista();
            if (esitoEl) esitoEl.textContent = risultato?.messaggio || `Accesso revocato per ${etichettaUnivoca}.`;
            // Pagina e conteggi si rileggono in sottofondo: con un filtro per stato la riga revocata può uscirne.
            void aggiornaAccountBanco();
        } catch (causa) {
            revocheInCorso.delete(id);
            const corrente = trovaRigaPerId(id);
            if (corrente) sincronizzaRiga(corrente);
            if (esitoEl) esitoEl.textContent = causa?.message || 'Impossibile completare la revoca. Riprova.';
        }
    });

    // La prima pagina arriva già nel documento: si mostra senza chiederla di nuovo al server.
    elenco.mostra(paginaAccount(utenti, righeUtenti));
    return aggiornaAccountBanco;
}
