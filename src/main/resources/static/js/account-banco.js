import { api } from './area-client.js';
import { ElencoPaginato } from './elenco-paginato.js';
import { aggiornaOptOfferteBanco } from './offerte-opt.js';
import { confermaOperazione } from './conferma.js';
import { collegaModificaEmail, confermaRiattivazione, descriviConservazione } from './azioni-account-banco.js';

const RUOLI_ACCOUNT = { OPT: 'OPT', OPERATORE: 'Operatore' };
const TIPOLOGIE_OPERATORE = { INTERNO_BANCO: 'Interno del Banco', ESTERNO_PAGATO_BANCO: 'Esterno pagato dal Banco' };
const STATI_ACCOUNT = { ATTIVO: 'Attivo', IN_ATTESA_DI_ATTIVAZIONE: 'In attesa di attivazione', REVOCATO: 'Revocato' };
/** Attributi con cui il server scrive nell'elenco i conteggi per stato di tutti gli account, per la panoramica. */
const CONTEGGI_ACCOUNT = ['accountAttivo', 'accountInAttesaDiAttivazione', 'accountRevocato'];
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
    const riattivazioniInCorso = new Set();
    // Ultimo esito per account: sopravvive ai refresh che sostituiscono le righe.
    const esitiAccount = new Map();

    const trovaRigaPerId = id => righeUtenti.find(r => r.dataset?.id === id) ?? null;
    const dettaglio = document.getElementById('account-dettaglio');
    const campoProfilo = campo => dettaglio.querySelector(`[data-account-${campo}]`);
    const inCorso = id => revocheInCorso.has(id) || reinviiInCorso.has(id) || riattivazioniInCorso.has(id);
    // Un account revocato in questa pagina non si revoca né si reinvita più; si può solo riattivare.
    const occupato = id => inCorso(id) || revocheConfermate.has(id);

    /** Scrive l'esito dell'account in un nodo di stato, della riga o della scheda. */
    const scriviEsito = (nodo, id) => {
        const esito = esitiAccount.get(id);
        nodo.dataset.esito = esito?.tipo ?? '';
        nodo.textContent = esito?.testo ?? '';
    };

    const mostraProfilo = riga => {
        const { id, nome, ruolo, email, comune, stato, referente, referenteTelefono, referenteEmail, orari } = riga.dataset;
        const opt = ruolo === 'OPT';
        const revocato = stato === 'REVOCATO';
        const valori = { nome, ruolo: RUOLI_ACCOUNT[ruolo], email, comune, stato: STATI_ACCOUNT[stato],
            riferimento: riferimentoLeggibile(riga.dataset), referente: referente || 'Non indicato',
            'telefono-referente': referenteTelefono || 'Non indicato', 'email-avvisi': referenteEmail || 'Quella di accesso',
            orari: orari || 'Non indicati' };
        for (const [campo, valore] of Object.entries(valori)) {
            const nodo = campoProfilo(campo);
            if (nodo) nodo.textContent = valore || '—';
        }
        for (const voce of dettaglio.querySelectorAll('[data-account-voce-opt]')) voce.hidden = !opt;
        campoProfilo('riferimento-label').textContent = opt ? 'Codice struttura' : 'Tipologia';
        campoProfilo('modifica-email').hidden = !opt || revocato;
        campoProfilo('riattiva').hidden = !revocato;
        campoProfilo('azioni').hidden = !opt && !revocato;
        const conservazione = campoProfilo('conservazione');
        if (conservazione) conservazione.textContent = revocato ? descriviConservazione(riga.dataset) : '';
        const riattiva = dettaglio.querySelector('button[data-riattiva]');
        if (riattiva) riattiva.disabled = inCorso(id);
        const esito = campoProfilo('esito');
        if (esito) scriviEsito(esito, id);
    };

    // Il pannello si chiude anche toccando lo sfondo: un clic fuori dal suo riquadro arriva al dialog stesso.
    dettaglio?.addEventListener('click', event => {
        if (event.target !== dettaglio) return;
        const r = dettaglio.getBoundingClientRect();
        const dentro = event.clientX >= r.left && event.clientX <= r.right && event.clientY >= r.top && event.clientY <= r.bottom;
        if (!dentro) dettaglio.close();
    });

    const pulsanteDettaglio = riga => (riga && !riga.hidden ? riga.querySelector('button[data-dettaglio-account]') : null);
    // Restano al loro posto quando cambiano le righe: la ricerca, se è visibile, altrimenti il titolo dell'elenco.
    const controlloStabile = () => (elenco.strumenti.hidden ? null : elenco.ricerca)
        ?? document.getElementById('account-titolo');

    dettaglio?.addEventListener('close', () => {
        const ritorno = pulsanteDettaglio(trovaRigaPerId(idProfilo));
        idProfilo = null;
        (ritorno ?? controlloStabile())?.focus();
    });

    const mostraEsitoRiga = riga => {
        if (!esitiAccount.has(riga.dataset.id) && !riga.querySelector('[data-esito-account]')) return;
        scriviEsito(esitoDellaRiga(riga), riga.dataset.id);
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

    /** Riga riattivata prima della rilettura: stato nuovo, niente più Riattiva, di nuovo la revoca se c'era. */
    const segnaRiattivata = (riga, stato) => {
        riga.dataset.stato = stato;
        delete riga.dataset.conservatoFino;
        delete riga.dataset.profiloConservato;
        const statoLabel = riga.querySelector('.status-label');
        if (statoLabel) statoLabel.textContent = STATI_ACCOUNT[stato] ?? stato;
        riga.querySelector('button[data-riattiva]')?.remove();
        const btnRevoca = riga.querySelector(SELETTORE_REVOCA);
        if (btnRevoca) Object.assign(btnRevoca, { textContent: 'Revoca', disabled: false, hidden: false });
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
        const btnRiattiva = riga.querySelector('button[data-riattiva]');
        if (btnRiattiva) btnRiattiva.disabled = riattivazioniInCorso.has(id);
        mostraEsitoRiga(riga);
    };

    const sincronizzaAccount = id => {
        const riga = trovaRigaPerId(id);
        if (!riga) return;
        sincronizzaRiga(riga);
        if (dettaglio?.open && idProfilo === id) mostraProfilo(riga);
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

    /** Allinea le righe della pagina mostrata a revoche, reinvii ed esiti in corso e al profilo aperto. */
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
            const conFocus = document.activeElement;
            const rigaConFocus = righeUtenti.find(riga => riga.contains(conFocus));
            Object.assign(utenti.dataset, conteggi);
            righeUtenti = righe;
            aggiornaLista();
            // Le righe vecchie escono dal documento subito dopo: il focus si controlla a pagina sostituita.
            if (rigaConFocus) queueMicrotask(() => ripristinaFocus(conFocus, rigaConFocus.dataset.id));
        },
        cercaEtichetta: 'Cerca account',
        segnaposto: 'Nome, referente, codice, email o comune',
        filtri: [{ chiave: 'ruolo', etichetta: 'Ruolo', voci: Object.entries(RUOLI_ACCOUNT) },
            { chiave: 'stato', etichetta: 'Stato', voci: Object.entries(STATI_ACCOUNT) }],
        colonne: ['Account', 'Email', 'Comune', 'Stato', ''],
        nomi: ['account', 'account'],
        vuoto: 'Nessun account registrato.'
    });

    // Agisce solo se la pagina nuova ha tolto dal documento l'elemento che aveva il focus: il focus passa alla stessa
    // riga ricaricata o, se la ricerca o un filtro la escludono, a un controllo stabile. Un focus spostato altrove resta.
    const ripristinaFocus = (elemento, id) => {
        const attivo = document.activeElement;
        const perso = !attivo || attivo === document.body || attivo === elemento;
        if (!perso || utenti.contains(elemento)) return;
        (pulsanteDettaglio(trovaRigaPerId(id)) ?? controlloStabile())?.focus();
    };

    /** Ricarica la pagina mostrata con la ricerca attuale, poi l'elenco delle OPT nelle offerte. */
    const aggiornaAccountBanco = async () => {
        await elenco.carica();
        await Promise.resolve(aggiornaOfferte?.()).catch(() => {});
    };

    const apriDettaglio = riga => {
        if (!dettaglio || !riga?.dataset?.id || dettaglio.open) return;
        idProfilo = riga.dataset.id;
        moduloEmail.chiudi();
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

    // Se il pulsante usato sparisce mentre ha il focus, il focus passa al nome dell'account: nella scheda, se è aperta,
    // altrimenti sulla stessa riga.
    const conservaFocus = id => {
        const attivo = document.activeElement;
        if (attivo && attivo !== document.body && !attivo.hidden && !attivo.closest?.('[hidden]')) return;
        if (dettaglio?.open) return campoProfilo('nome')?.focus();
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
            // Pagina e conteggi si rileggono in sottofondo: con un filtro per stato la riga revocata può uscirne.
            void aggiornaAccountBanco();
        } catch (causa) {
            revocheInCorso.delete(id);
            impostaEsito(id, 'errore', causa?.messaggioServer || causa?.message || 'Impossibile completare la revoca. Riprova.');
        }
    };

    /** Riattiva un account revocato, dalla sua riga o dalla scheda; la pagina si rilegge in sottofondo. */
    const riattivaAccount = async riga => {
        const id = riga.dataset.id;
        if (inCorso(id)) return;
        if (!await conferma(confermaRiattivazione(riga.dataset))) return;
        if (inCorso(id)) return;

        riattivazioniInCorso.add(id);
        avviaAzione(id, 'Riattivazione dell’accesso in corso…');
        try {
            const risorsa = riga.dataset.ruolo === 'OPERATORE' ? 'operatori' : 'opt';
            const esito = await api(`/api/${risorsa}/${encodeURIComponent(id)}/riattiva`, { method: 'POST' });
            riattivazioniInCorso.delete(id);
            revocheConfermate.delete(id);
            const attuale = trovaRigaPerId(id);
            if (attuale && esito?.stato) segnaRiattivata(attuale, esito.stato);
            esitiAccount.set(id, { tipo: esito?.erroreInvio ? 'errore' : 'ok', testo: esito?.messaggio || 'Accesso riattivato.' });
            aggiornaLista();
            conservaFocus(id);
            void aggiornaAccountBanco();
        } catch (causa) {
            riattivazioniInCorso.delete(id);
            impostaEsito(id, 'errore', causa?.messaggioServer || causa?.message || 'Impossibile riattivare l’account. Riprova.');
        }
    };

    /** Dopo il cambio email la riga e la scheda mostrano subito il nuovo indirizzo, poi la pagina si rilegge. */
    const dopoCambioEmail = (id, esito) => {
        const riga = trovaRigaPerId(id);
        if (riga && esito?.email) riga.dataset.email = esito.email;
        impostaEsito(id, esito?.erroreInvio ? 'errore' : 'ok', esito?.messaggio || 'Email di accesso aggiornata.');
        void aggiornaAccountBanco();
    };

    const moduloEmail = collegaModificaEmail(dettaglio, {
        accountAperto: () => trovaRigaPerId(idProfilo)?.dataset ?? null,
        conferma,
        dopoCambio: dopoCambioEmail
    });

    dettaglio?.querySelector('button[data-riattiva]')?.addEventListener('click', () => {
        const riga = trovaRigaPerId(idProfilo);
        if (riga) void riattivaAccount(riga);
    });

    utenti.addEventListener('click', event => {
        const azione = event.target.closest(`button[data-dettaglio-account], button[data-reinvia-invito], button[data-riattiva], ${SELETTORE_REVOCA}`);
        if (!azione || azione.disabled) return;
        const riga = azione.closest('.account-row');
        if (!riga?.dataset?.id) return;
        if (azione.hasAttribute('data-dettaglio-account')) return apriDettaglio(riga);
        if (azione.hasAttribute('data-reinvia-invito')) return reinviaInvito(riga);
        if (azione.hasAttribute('data-riattiva')) return riattivaAccount(riga);
        return revocaAccount(azione, riga);
    });

    // La prima pagina arriva già nel documento: si mostra senza chiederla di nuovo al server.
    elenco.mostra(paginaAccount(utenti, righeUtenti));
    return aggiornaAccountBanco;
}
