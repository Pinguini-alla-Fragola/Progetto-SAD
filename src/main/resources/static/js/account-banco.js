import { api } from './area-client.js';
import { el } from './dom.js';
import { ElencoPaginato } from './elenco-paginato.js';
import { aggiornaOptOfferteBanco } from './offerte-opt.js';
import { confermaOperazione } from './conferma.js';
import { PannelloLaterale } from './pannello-laterale.js';
import { datiPannello, esitoPannello, fattiPannello, icona, rigaCompatta } from './pannello-contenuti.js';
import {
    collegaModificaEmail, confermaRiattivazione, descriviConservazione, sezioneModificaEmail
} from './azioni-account-banco.js';

const STATI_ACCOUNT = { ATTIVO: 'Attivo', IN_ATTESA_DI_ATTIVAZIONE: 'Da attivare', REVOCATO: 'Revocato' };
const VOCI_STATO = [['ATTIVO', 'Attivi'], ['IN_ATTESA_DI_ATTIVAZIONE', 'Da attivare'], ['REVOCATO', 'Revocati']];
const PUNTI_STATO = { ATTIVO: 'ok', IN_ATTESA_DI_ATTIVAZIONE: 'attesa', REVOCATO: 'spento' };
const OPERATORI = {
    INTERNO_BANCO: ['Operatore interno', 'Operatore interno del Banco'],
    ESTERNO_PAGATO_BANCO: ['Operatore esterno', 'Operatore esterno pagato dal Banco']
};
/** Attributi con cui il server scrive nell'elenco i conteggi per stato di tutti gli account, per pillole e panoramica. */
const CONTEGGI_ACCOUNT = {
    accountAttivo: 'ATTIVO', accountInAttesaDiAttivazione: 'IN_ATTESA_DI_ATTIVAZIONE', accountRevocato: 'REVOCATO'
};
const ORA_DI_ROMA = { timeZone: 'Europe/Rome' };
const GIORNO = new Intl.DateTimeFormat('it-IT', { ...ORA_DI_ROMA, day: 'numeric', month: 'short' });
const GIORNO_ANNO = new Intl.DateTimeFormat('it-IT', { ...ORA_DI_ROMA, day: 'numeric', month: 'short', year: 'numeric' });
const ORA = new Intl.DateTimeFormat('it-IT', { ...ORA_DI_ROMA, hour: 'numeric', minute: '2-digit' });

const data = valore => {
    const istante = valore ? new Date(valore) : null;
    return istante && !Number.isNaN(istante.getTime()) ? istante : null;
};
const risorsa = dati => (dati.ruolo === 'OPERATORE' ? 'operatori' : 'opt');

/** Ruolo in breve per la riga e per esteso per il dettaglio: un'OPT con il suo codice, un operatore con la tipologia. */
function ruolo(dati, esteso = false) {
    if (dati.ruolo === 'OPT') return esteso && dati.riferimento ? `OPT · codice struttura ${dati.riferimento}` : 'OPT';
    return OPERATORI[dati.riferimento]?.[esteso ? 1 : 0] ?? 'Operatore';
}

/**
 * Riquadro dello stato nel dettaglio: per un account da attivare dice quando è partito il link e fino a quando vale,
 * per uno revocato che cosa ritrova se viene riattivato.
 *
 * @param {Record<string, string>} dati attributi della riga
 * @param {Date} ora istante di riferimento
 * @returns {HTMLElement | null}
 */
export function riquadroStato(dati, ora = new Date()) {
    if (dati.stato === 'REVOCATO') {
        return esitoPannello({ tono: 'no', titolo: 'Accesso revocato', testo: descriviConservazione(dati) });
    }
    if (dati.stato !== 'IN_ATTESA_DI_ATTIVAZIONE') return null;
    const inviato = data(dati.invitoInviatoIl);
    const scadenza = data(dati.invitoScadenza);
    let testo = 'Nessun link valido: inviane uno nuovo.';
    if (inviato && scadenza) {
        testo = `Link inviato il ${GIORNO.format(inviato)} alle ${ORA.format(inviato)}. `
            + (scadenza > ora ? `Scade il ${GIORNO.format(scadenza)}.` : `È scaduto il ${GIORNO.format(scadenza)}.`);
    }
    return esitoPannello({ tono: 'attesa', icona: 'clock', titolo: 'Account da attivare', testo });
}

const ELENCO_COMUNI = new Intl.ListFormat('it', { type: 'conjunction' });

/** Comuni in cui un operatore lavora oltre a quello del Banco, dal dato della riga separato da «|». */
const altriComuni = dati => (dati.altriComuni ? dati.altriComuni.split('|').filter(Boolean) : []);

/**
 * Comuni dell'account nel dettaglio: il comune del Banco e, per un operatore, gli altri in cui lavora, come «Napoli,
 * Casoria e Portici».
 *
 * @param {Record<string, string>} dati attributi della riga
 * @returns {string | undefined}
 */
export function comuniAccount(dati) {
    const altri = altriComuni(dati);
    return dati.comune && altri.length ? ELENCO_COMUNI.format([dati.comune, ...altri]) : dati.comune;
}

/** Comune nella riga dell'elenco, corto: «Napoli +2» per un operatore che lavora anche in altri due comuni. */
export function comuneRiga(dati) {
    const altri = altriComuni(dati);
    return dati.comune && altri.length ? `${dati.comune} +${altri.length}` : dati.comune;
}

/** Riga del dettaglio con una spiegazione a sinistra e il suo pulsante a destra, come «Revoca l’accesso». */
function rigaAzione(titolo, spiegazione, pulsante) {
    const riga = el('div', null, 'pannello-azione');
    const testo = el('div');
    testo.append(el('strong', titolo), el('p', spiegazione));
    riga.append(testo, pulsante);
    return riga;
}

function bottone(testo, classe, azione, nomeIcona) {
    const nodo = el('button', null, 'btn ' + classe);
    nodo.type = 'button';
    if (nomeIcona) nodo.append(icona(nomeIcona));
    nodo.append(testo);
    nodo.addEventListener('click', azione);
    return nodo;
}

/** Legge pagina, dimensione e totale scritti dal server sull'elenco. */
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
 * Collega l'elenco Account del Banco: righe compatte che aprono il dettaglio in un pannello laterale, dove stanno le
 * azioni (rinvio del link, revoca, riattivazione, cambio email). Revoche, reinvii ed esiti restano allineati anche
 * quando una rilettura sostituisce le righe o arriva in ritardo.
 *
 * @param {HTMLElement | null} utenti elenco con le righe scritte dal server
 * @returns {() => Promise<void>} rilegge la pagina mostrata, per chi crea o importa account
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
        aggiornaOfferte = () => aggiornaOptOfferteBanco(),
        adesso = () => new Date()
    } = {}
) {
    if (!utenti) return async () => {};

    /** Account della pagina mostrata, per identificativo: dati della riga e il suo pulsante. */
    let righe = new Map();
    let idAperto = null;
    let datiAperti = null;
    let firmaAperta = '';
    const revocheInCorso = new Set();
    const revocheConfermate = new Set();
    const reinviiInCorso = new Set();
    const riattivazioniInCorso = new Set();
    // Ultimo esito per account: sopravvive alle riletture che sostituiscono le righe.
    const esitiAccount = new Map();
    const inCorso = id => revocheInCorso.has(id) || reinviiInCorso.has(id) || riattivazioniInCorso.has(id);

    const ospite = utenti.closest?.('[role="tabpanel"]') ?? utenti.parentElement;
    const dettaglio = new PannelloLaterale({
        ospite, etichetta: 'Account', chiudi: 'Chiudi il dettaglio', onChiusura: () => dopoChiusura()
    });
    // Nodi che restano gli stessi a ogni aggiornamento del dettaglio: lo stato annunciato e il modulo dell'email.
    const esitoDettaglio = el('p', null, 'account-esito');
    esitoDettaglio.setAttribute('role', 'status');
    const sezioneEmail = sezioneModificaEmail();

    /** Dati mostrati per un account: una revoca appena confermata vale anche contro una rilettura più vecchia. */
    const datiAttuali = id => {
        const dati = righe.get(id)?.dati ?? (id === idAperto ? datiAperti : null);
        if (dati && revocheConfermate.has(id) && dati.stato !== 'REVOCATO') dati.stato = 'REVOCATO';
        return dati;
    };

    const scriviEsito = (nodo, id) => {
        const esito = esitiAccount.get(id);
        nodo.dataset.esito = esito?.tipo ?? '';
        nodo.textContent = esito?.testo ?? '';
    };

    const contenutoDettaglio = dati => {
        const { id, stato } = dati;
        const revocato = stato === 'REVOCATO';
        const occupato = inCorso(id);
        const corpo = [
            fattiPannello([[dati.ruolo === 'OPT' ? 'building' : 'people', ruolo(dati, true)], ['pin', comuniAccount(dati)],
                ['mail', dati.email]]),
            riquadroStato(dati, adesso()),
            dati.ruolo === 'OPT' ? datiPannello([['Referente', dati.referente], ['Telefono del referente', dati.referenteTelefono]])
                : null,
            datiPannello([['Creato da', dati.creatoDa], ['Creato il', data(dati.creatoIl) && GIORNO_ANNO.format(data(dati.creatoIl))]])
        ];
        if (!revocato) {
            corpo.push(sezioneEmail, rigaAzione('Revoca l’accesso', 'L’account non potrà più entrare. Puoi riattivarlo dopo.',
                Object.assign(bottone('Revoca', 'btn-ghost btn-ghost-danger btn-sm', () => revoca(id)), { disabled: occupato })));
        }
        corpo.push(esitoDettaglio);
        const piede = [];
        if (revocato) {
            piede.push(Object.assign(bottone('Riattiva l’accesso', 'btn-primary', () => riattiva(id)), { disabled: occupato }));
        } else if (stato === 'IN_ATTESA_DI_ATTIVAZIONE') {
            piede.push(Object.assign(bottone('Rinvia il link di attivazione', 'btn-primary', () => reinvia(id), 'mail'),
                { disabled: occupato }));
        }
        scriviEsito(esitoDettaglio, id);
        return { titolo: dati.nome, corpo: corpo.filter(Boolean), piede };
    };

    /** Ridisegna il dettaglio aperto solo se è cambiato qualcosa: così il fuoco resta dov'è. */
    const aggiornaDettaglio = () => {
        if (!dettaglio.aperto || !idAperto) return;
        const dati = datiAttuali(idAperto);
        if (!dati) return;
        datiAperti = dati;
        scriviEsito(esitoDettaglio, idAperto);
        const firma = JSON.stringify([dati, inCorso(idAperto)]);
        if (firma === firmaAperta) return;
        firmaAperta = firma;
        dettaglio.aggiorna(contenutoDettaglio(dati));
    };

    const apriDettaglio = (id, pulsante) => {
        const dati = datiAttuali(id);
        if (!dati) return;
        if (idAperto !== id) moduloEmail.chiudi();
        idAperto = id;
        datiAperti = dati;
        firmaAperta = JSON.stringify([dati, inCorso(id)]);
        dettaglio.apri({ ...contenutoDettaglio(dati), origine: pulsante });
    };

    /** Riga compatta di un account: pallino e testo dello stato, nome con l'email sotto, ruolo e comune. */
    const costruisciRiga = dati => {
        const riga = rigaCompatta({
            titolo: dati.nome, sotto: dati.email, fase: [ruolo(dati), comuneRiga(dati)].filter(Boolean).join(' · '),
            quando: STATI_ACCOUNT[dati.stato] ?? dati.stato, punto: PUNTI_STATO[dati.stato],
            apri: pulsante => apriDettaglio(dati.id, pulsante)
        });
        // Gli stessi attributi delle righe del server: la rubrica di riserva li legge da qui.
        Object.assign(riga.dataset, { id: dati.id, ruolo: dati.ruolo, nome: dati.nome, riferimento: dati.riferimento ?? '' });
        return riga;
    };

    /** Allinea pallino e stato della riga ai dati, per esempio subito dopo una revoca. */
    const aggiornaRiga = id => {
        const riga = righe.get(id)?.riga;
        const dati = datiAttuali(id);
        if (!riga || !dati) return;
        const punto = riga.querySelector('.riga-punto');
        if (punto) punto.dataset.punto = PUNTI_STATO[dati.stato] ?? '';
        riga.dataset.stato = dati.stato;
        const stato = riga.querySelector('.riga-quando');
        if (stato) stato.textContent = STATI_ACCOUNT[dati.stato] ?? dati.stato;
    };

    const sincronizza = id => {
        aggiornaRiga(id);
        if (id === idAperto) aggiornaDettaglio();
    };

    const impostaEsito = (id, tipo, testo) => {
        esitiAccount.set(id, { tipo, testo });
        sincronizza(id);
    };

    // Una nuova azione toglie le conferme riuscite degli altri account: restano solo errori e operazioni in corso.
    const avviaAzione = (id, testo) => {
        for (const [altro, esito] of esitiAccount) {
            if (altro !== id && esito.tipo === 'ok') esitiAccount.delete(altro);
        }
        impostaEsito(id, 'attesa', testo);
    };

    const pulsanteDi = id => righe.get(id)?.riga.querySelector('button') ?? null;
    // Restano al loro posto quando cambiano le righe: la ricerca, se è visibile, altrimenti il titolo dell'elenco.
    const controlloStabile = () => (elenco.strumenti.hidden ? null : elenco.ricerca)
        ?? document.getElementById('account-titolo');

    function dopoChiusura() {
        const pulsante = pulsanteDi(idAperto);
        pulsante?.removeAttribute('aria-current');
        idAperto = null;
        datiAperti = null;
        moduloEmail.chiudi();
        const attivo = document.activeElement;
        if (!attivo || attivo === document.body || dettaglio.elemento?.contains?.(attivo)) (pulsante ?? controlloStabile())?.focus();
    }

    // Le righe del server portano solo i dati: vanno lette prima che l'elenco prenda il contenitore.
    const datiIniziali = Array.from(utenti.children, riga => ({ ...riga.dataset }));
    const elenco = new ElencoPaginato(utenti, {
        leggi: async parametri => {
            const html = await caricaHtmlDashboard(parametri);
            const nuovoElenco = new DOMParser().parseFromString(html, 'text/html').getElementById('account');
            if (!nuovoElenco) throw new Error('Impossibile aggiornare l’elenco account');
            const dati = Array.from(nuovoElenco.children, riga => ({ ...riga.dataset }));
            const conteggi = Object.fromEntries(Object.keys(CONTEGGI_ACCOUNT)
                .filter(chiave => nuovoElenco.dataset[chiave] != null)
                .map(chiave => [chiave, nuovoElenco.dataset[chiave]]));
            return { ...paginaAccount(nuovoElenco, dati.map(costruisciRiga)), dati, conteggi };
        },
        // Righe e conteggi cambiano solo con la pagina mostrata: una risposta superata non li tocca.
        primaDiMostrare: ({ righe: nodi, dati, conteggi = {} }) => {
            const conFocus = document.activeElement;
            const idConFocus = [...righe].find(([, voce]) => voce.riga.contains(conFocus))?.[0];
            Object.assign(utenti.dataset, conteggi);
            mostraConteggi();
            righe = new Map(dati.map((voce, indice) => [voce.id, { dati: voce, riga: nodi[indice] }]));
            for (const id of righe.keys()) aggiornaRiga(id);
            pulsanteDi(idAperto)?.setAttribute('aria-current', 'true');
            aggiornaDettaglio();
            // Le righe vecchie escono dal documento subito dopo: il focus si controlla a pagina sostituita.
            if (idConFocus) queueMicrotask(() => ripristinaFocus(conFocus, idConFocus));
        },
        cercaEtichetta: 'Cerca account',
        segnaposto: 'Nome, email, codice o comune',
        filtri: [{ chiave: 'stato', etichetta: 'Stato', voci: VOCI_STATO, pillole: true }],
        nomi: ['account', 'account'],
        vuoto: 'Nessun account registrato.'
    });

    /** Conteggi di tutti gli account accanto alle pillole, con il totale su «Tutti». */
    function mostraConteggi() {
        const perStato = Object.fromEntries(Object.entries(CONTEGGI_ACCOUNT)
            .map(([chiave, stato]) => [stato, Number(utenti.dataset[chiave] ?? 0)]));
        elenco.conteggiFiltro('stato', { ...perStato, '': Object.values(perStato).reduce((a, b) => a + b, 0) });
    }

    // Agisce solo se la pagina nuova ha tolto dal documento l'elemento che aveva il focus: il focus passa alla stessa
    // riga ricaricata o, se la ricerca o un filtro la escludono, a un controllo stabile. Un focus spostato altrove resta.
    const ripristinaFocus = (elemento, id) => {
        const attivo = document.activeElement;
        const perso = !attivo || attivo === document.body || attivo === elemento;
        if (!perso || utenti.contains(elemento)) return;
        (pulsanteDi(id) ?? controlloStabile())?.focus();
    };

    /** Rilegge la pagina mostrata con la ricerca attuale, poi l'elenco delle OPT nelle offerte. */
    const aggiornaAccountBanco = async () => {
        await elenco.carica();
        await Promise.resolve(aggiornaOfferte?.()).catch(() => {});
    };

    const messaggioCausa = (causa, ripiego) => causa?.messaggioServer || causa?.message || ripiego;

    const reinvia = async id => {
        const dati = datiAttuali(id);
        if (!dati || inCorso(id) || revocheConfermate.has(id)) return;
        if (!await conferma({ titolo: 'Inviare un nuovo link di attivazione?', testo: 'Il link precedente smette di funzionare.',
            azione: 'Invia' })) return;
        if (inCorso(id)) return;
        reinviiInCorso.add(id);
        avviaAzione(id, 'Invio del nuovo link di attivazione in corso…');
        try {
            const risultato = await api(`/api/${risorsa(dati)}/${encodeURIComponent(id)}/reinvia-invito`, { method: 'POST' });
            reinviiInCorso.delete(id);
            impostaEsito(id, 'ok', risultato?.messaggio || `Link inviato a ${dati.email || dati.nome}.`);
            // La rilettura porta la data del nuovo link e la sua scadenza.
            void aggiornaAccountBanco();
        } catch (causa) {
            reinviiInCorso.delete(id);
            impostaEsito(id, 'errore', messaggioCausa(causa, 'Impossibile inviare il link. Riprova.'));
        }
    };

    const revoca = async id => {
        const dati = datiAttuali(id);
        if (!dati || inCorso(id) || revocheConfermate.has(id)) return;
        if (!await conferma({ titolo: `Revocare l’accesso di ${dati.nome}?`,
            testo: 'Non potrà più entrare in PICUS. Puoi riattivarlo quando vuoi.', azione: 'Revoca', pericolo: true
        })) return;
        if (inCorso(id) || revocheConfermate.has(id)) return;
        revocheInCorso.add(id);
        avviaAzione(id, 'Revoca dell’accesso in corso…');
        try {
            const risultato = await api(`/api/${risorsa(dati)}/${encodeURIComponent(id)}/revoca`, { method: 'POST' });
            revocheInCorso.delete(id);
            revocheConfermate.add(id);
            impostaEsito(id, 'ok', risultato?.messaggio || 'Accesso revocato.');
            // Pagina e conteggi si rileggono in sottofondo: con un filtro per stato la riga può uscirne.
            void aggiornaAccountBanco();
        } catch (causa) {
            revocheInCorso.delete(id);
            impostaEsito(id, 'errore', messaggioCausa(causa, 'Impossibile completare la revoca. Riprova.'));
        }
    };

    const riattiva = async id => {
        const dati = datiAttuali(id);
        if (!dati || inCorso(id)) return;
        if (!await conferma(confermaRiattivazione(dati))) return;
        if (inCorso(id)) return;
        riattivazioniInCorso.add(id);
        avviaAzione(id, 'Riattivazione dell’accesso in corso…');
        try {
            const esito = await api(`/api/${risorsa(dati)}/${encodeURIComponent(id)}/riattiva`, { method: 'POST' });
            riattivazioniInCorso.delete(id);
            revocheConfermate.delete(id);
            const attuali = datiAttuali(id);
            if (attuali && esito?.stato) {
                attuali.stato = esito.stato;
                delete attuali.conservatoFino;
                delete attuali.profiloConservato;
            }
            impostaEsito(id, esito?.erroreInvio ? 'errore' : 'ok', esito?.messaggio || 'Accesso riattivato.');
            void aggiornaAccountBanco();
        } catch (causa) {
            riattivazioniInCorso.delete(id);
            impostaEsito(id, 'errore', messaggioCausa(causa, 'Impossibile riattivare l’account. Riprova.'));
        }
    };

    const moduloEmail = collegaModificaEmail(sezioneEmail, {
        accountAperto: () => (idAperto ? datiAttuali(idAperto) : null),
        conferma,
        dopoCambio: (id, esito) => {
            const dati = datiAttuali(id);
            if (dati && esito?.email) dati.email = esito.email;
            impostaEsito(id, esito?.erroreInvio ? 'errore' : 'ok', esito?.messaggio || 'Email di accesso aggiornata.');
            void aggiornaAccountBanco();
        }
    });

    // La prima pagina arriva già nel documento: le righe del server diventano righe compatte senza chiederla di nuovo.
    elenco.mostra({ ...paginaAccount(utenti, datiIniziali.map(costruisciRiga)), dati: datiIniziali });
    return aggiornaAccountBanco;
}
