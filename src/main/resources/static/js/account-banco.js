import { iscrivi } from './aggiornamenti.js';
import { api } from './area-client.js';
import { el } from './dom.js';
import { mostraAttesa, mostraEsito } from './esiti-form.js';
import { ElencoPaginato } from './elenco-paginato.js';
import { ilGiorno } from './formato-data.js';
import { aggiornaOptOfferteBanco } from './offerte-opt.js';
import { confermaOperazione } from './conferma.js';
import { PannelloLaterale } from './pannello-laterale.js';
import { datiPannello, esitoPannello, fattiPannello, icona, rigaCompatta } from './pannello-contenuti.js';
import {
    collegaModificaEmail, confermaRiattivazione, descriviConservazione, sezioneModificaEmail
} from './azioni-account-banco.js';
import { collegaModificaAnagrafica, sezioneModificaAnagrafica } from './anagrafica-opt-banco.js';

const STATI_ACCOUNT = { ATTIVO: 'Attivo', IN_ATTESA_DI_ATTIVAZIONE: 'Da attivare', REVOCATO: 'Revocato' };
const VOCI_STATO = [['ATTIVO', 'Attivi'], ['IN_ATTESA_DI_ATTIVAZIONE', 'Da attivare'], ['REVOCATO', 'Revocati']];
const PUNTI_STATO = { ATTIVO: 'ok', IN_ATTESA_DI_ATTIVAZIONE: 'attesa', REVOCATO: 'spento' };
const OPERATORI = {
    INTERNO_BANCO: ['Operatore interno', 'Operatore interno del Banco'],
    ESTERNO_PAGATO_BANCO: ['Operatore esterno', 'Operatore esterno pagato dal Banco']
};
/** Messaggi delle azioni del dettaglio: in corso, riuscita e non riuscita. */
const AZIONI = {
    reinvio: {
        conferma: () => ({ titolo: 'Inviare un nuovo link di attivazione?', testo: 'Il link precedente smette di funzionare.',
            azione: 'Invia' }),
        inCorso: 'Invio del link di attivazione',
        riuscita: dati => `Link inviato a ${dati.email || dati.nome}.`,
        errore: 'Link non inviato. Riprova.',
        percorso: 'reinvia-invito'
    },
    revoca: {
        conferma: dati => ({ titolo: `Revocare l’accesso di ${dati.nome}?`,
            testo: 'Non potrà più entrare in PICUS. Puoi riattivarlo quando vuoi.', azione: 'Revoca', pericolo: true }),
        inCorso: 'Revoca dell’accesso',
        // Riga e dettaglio mostrano già l'accesso revocato: nessun testo in più.
        riuscita: () => '',
        errore: 'Revoca non riuscita. Riprova.',
        percorso: 'revoca'
    },
    riattivazione: {
        conferma: confermaRiattivazione,
        inCorso: 'Riattivazione dell’accesso',
        riuscita: () => 'Accesso riattivato.',
        errore: 'Riattivazione non riuscita. Riprova.',
        percorso: 'riattiva'
    }
};
const ORA_DI_ROMA = { timeZone: 'Europe/Rome' };
const GIORNO = new Intl.DateTimeFormat('it-IT', { ...ORA_DI_ROMA, day: 'numeric', month: 'short' });
const GIORNO_ANNO = new Intl.DateTimeFormat('it-IT', { ...ORA_DI_ROMA, day: 'numeric', month: 'short', year: 'numeric' });
const ORA = new Intl.DateTimeFormat('it-IT', { ...ORA_DI_ROMA, hour: 'numeric', minute: '2-digit' });

const data = valore => {
    const istante = valore ? new Date(valore) : null;
    return istante && !Number.isNaN(istante.getTime()) ? istante : null;
};
/**
 * @typedef {object} AccountBanco account come lo restituisce {@code GET /api/utenze/account}
 * @property {string} id
 * @property {string} nome
 * @property {string} email
 * @property {string} [riferimento] codice struttura di un'OPT, tipologia di un operatore
 * @property {string} [comune]
 * @property {'OPT' | 'OPERATORE'} ruolo
 * @property {string} stato
 * @property {string[]} [altriComuni]
 * @property {boolean} [profiloConservato]
 */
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
 * @param {AccountBanco} dati account letto dal server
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
        testo = `Link inviato ${ilGiorno(GIORNO.format(inviato))} alle ${ORA.format(inviato)}. `
            + (scadenza > ora ? `Scade ${ilGiorno(GIORNO.format(scadenza))}.`
                : `È scaduto ${ilGiorno(GIORNO.format(scadenza))}.`);
    }
    return esitoPannello({ tono: 'attesa', icona: 'clock', titolo: 'Account da attivare', testo });
}

const ELENCO_COMUNI = new Intl.ListFormat('it', { type: 'conjunction' });

/** Comuni in cui un operatore lavora oltre a quello del Banco. */
const altriComuni = dati => (Array.isArray(dati.altriComuni) ? dati.altriComuni : []);

/**
 * Comuni dell'account nel dettaglio: il comune del Banco e, per un operatore, gli altri in cui lavora, come «Napoli,
 * Casoria e Portici».
 *
 * @param {AccountBanco} dati account letto dal server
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


/** Pagina dell'elenco Account dall'API del modulo utenze. */
const leggiPaginaAccount = (parametri, opzioni) => api('/api/utenze/account?' + parametri, opzioni);

const messaggioCausa = (causa, ripiego) => causa?.messaggioServer || causa?.message || ripiego;

/**
 * Elenco Account del Banco con il suo dettaglio. Tiene lo stato che deve sopravvivere alle riletture: l'account
 * aperto, le azioni in corso, le revoche già confermate e l'ultimo esito di ogni account.
 */
class VistaAccountBanco {

    /** Account della pagina mostrata, per identificativo: dati letti dal server e la loro riga. */
    righe = new Map();
    idAperto = null;
    datiAperti = null;
    firmaAperta = '';
    /** Azione in corso per account: «reinvio», «revoca» o «riattivazione». */
    azioniInCorso = new Map();
    revocheConfermate = new Set();
    /** Ultimo esito per account: sopravvive alle riletture che sostituiscono le righe. */
    esitiAccount = new Map();

    constructor(utenti, { conferma, leggiAccount, aggiornaOfferte, adesso, collegaComune }) {
        Object.assign(this, { utenti, conferma, leggiAccount, aggiornaOfferte, adesso });
        const ospite = utenti.closest?.('[role="tabpanel"]') ?? utenti.parentElement;
        this.dettaglio = new PannelloLaterale({
            ospite, etichetta: 'Account', chiudi: 'Chiudi il dettaglio', onChiusura: () => this.dopoChiusura()
        });
        // Nodi che restano gli stessi a ogni aggiornamento del dettaglio: lo stato annunciato e il modulo dell'email.
        this.esitoDettaglio = el('p', null, 'picus-esito account-esito');
        this.esitoDettaglio.setAttribute('role', 'status');
        this.sezioneEmail = sezioneModificaEmail();
        this.sezioneAnagrafica = sezioneModificaAnagrafica(utenti.ownerDocument?.getElementById('nuova-opt-comune'));
        this.elenco = this.creaElenco();
        this.moduloEmail = collegaModificaEmail(this.sezioneEmail, {
            accountAperto: () => (this.idAperto ? this.datiAttuali(this.idAperto) : null),
            conferma,
            dopoCambio: (id, esito) => this.dopoCambioEmail(id, esito)
        });
        this.moduloAnagrafica = collegaModificaAnagrafica(this.sezioneAnagrafica, {
            accountAperto: () => (this.idAperto ? this.datiAttuali(this.idAperto) : null),
            conferma,
            dopoCambio: (id, esito) => this.dopoCambioAnagrafica(id, esito),
            ...(collegaComune ? { collegaComune } : {})
        });
    }

    creaElenco() {
        return new ElencoPaginato(this.utenti, {
            leggi: async (parametri, { automatica = false } = {}) => {
                const letta = await this.leggiAccount(parametri, { automatica });
                const dati = letta.elementi ?? [];
                return { ...letta, righe: dati.map(voce => this.costruisciRiga(voce)), dati };
            },
            // Righe e conteggi cambiano solo con la pagina mostrata: una risposta superata non li tocca.
            primaDiMostrare: letta => this.mostraPagina(letta),
            cercaEtichetta: 'Cerca account',
            segnaposto: 'Nome, email, codice o comune',
            filtri: [{ chiave: 'stato', etichetta: 'Stato', voci: VOCI_STATO, pillole: true }],
            nomi: ['account', 'account'],
            vuoto: 'Nessun account registrato.'
        });
    }

    /** Rilegge la pagina mostrata con la ricerca attuale, poi l'elenco delle OPT nelle offerte. */
    aggiornaAccountBanco = async () => {
        await this.elenco.carica();
        await Promise.resolve(this.aggiornaOfferte?.()).catch(() => {});
    };

    inCorso(id) {
        return this.azioniInCorso.has(id);
    }

    /** Dati mostrati per un account: una revoca appena confermata vale anche contro una rilettura più vecchia. */
    datiAttuali(id) {
        const dati = this.righe.get(id)?.dati ?? (id === this.idAperto ? this.datiAperti : null);
        if (dati && this.revocheConfermate.has(id) && dati.stato !== 'REVOCATO') dati.stato = 'REVOCATO';
        return dati;
    }

    mostraPagina({ righe: nodi, dati, perStato = {} }) {
        const conFocus = document.activeElement;
        const idConFocus = [...this.righe].find(([, voce]) => voce.riga.contains(conFocus))?.[0];
        this.mostraConteggi(perStato);
        this.righe = new Map(dati.map((voce, indice) => [voce.id, { dati: voce, riga: nodi[indice] }]));
        for (const id of this.righe.keys()) this.aggiornaRiga(id);
        this.pulsanteDi(this.idAperto)?.setAttribute('aria-current', 'true');
        this.aggiornaDettaglio();
        // Le righe vecchie escono dal documento subito dopo: il focus si controlla a pagina sostituita.
        if (idConFocus) queueMicrotask(() => this.ripristinaFocus(conFocus, idConFocus));
    }

    /** Conteggi di tutti gli account accanto alle pillole, con il totale su «Tutti». */
    mostraConteggi(perStato) {
        const conteggi = Object.fromEntries(VOCI_STATO.map(([stato]) => [stato, Number(perStato[stato] ?? 0)]));
        this.elenco.conteggiFiltro('stato', { ...conteggi, '': Object.values(conteggi).reduce((a, b) => a + b, 0) });
    }

    /** Riga compatta di un account: pallino e testo dello stato, nome con l'email sotto, ruolo e comune. */
    costruisciRiga(dati) {
        const riga = rigaCompatta({
            titolo: dati.nome, sotto: dati.email, fase: [ruolo(dati), comuneRiga(dati)].filter(Boolean).join(' · '),
            quando: STATI_ACCOUNT[dati.stato] ?? dati.stato, punto: PUNTI_STATO[dati.stato],
            apri: pulsante => this.apriDettaglio(dati.id, pulsante)
        });
        riga.dataset.id = dati.id;
        return riga;
    }

    /** Allinea pallino e stato della riga ai dati, per esempio subito dopo una revoca. */
    aggiornaRiga(id) {
        const riga = this.righe.get(id)?.riga;
        const dati = this.datiAttuali(id);
        if (!riga || !dati) return;
        const punto = riga.querySelector('.riga-punto');
        if (punto) punto.dataset.punto = PUNTI_STATO[dati.stato] ?? '';
        riga.dataset.stato = dati.stato;
        const stato = riga.querySelector('.riga-quando');
        if (stato) stato.textContent = STATI_ACCOUNT[dati.stato] ?? dati.stato;
    }

    pulsanteDi(id) {
        return this.righe.get(id)?.riga.querySelector('button') ?? null;
    }

    /** Resta al suo posto quando cambiano le righe: la ricerca, se è visibile, altrimenti il titolo dell'elenco. */
    controlloStabile() {
        return (this.elenco.strumenti.hidden ? null : this.elenco.ricerca) ?? document.getElementById('account-titolo');
    }

    // Agisce solo se la pagina nuova ha tolto dal documento l'elemento che aveva il focus: il focus passa alla stessa
    // riga ricaricata o, se la ricerca o un filtro la escludono, a un controllo stabile. Un focus spostato altrove resta.
    ripristinaFocus(elemento, id) {
        const attivo = document.activeElement;
        const perso = !attivo || attivo === document.body || attivo === elemento;
        if (!perso || this.utenti.contains(elemento)) return;
        (this.pulsanteDi(id) ?? this.controlloStabile())?.focus();
    }

    /** Scrive l'esito dell'account nel riquadro del dettaglio, solo se è cambiato: un ridisegno non lo ripete. */
    scriviEsito(nodo, id) {
        const esito = this.esitiAccount.get(id);
        const firma = esito ? `${esito.tipo}:${esito.testo}` : '';
        if (nodo.firmaEsito === firma) return;
        nodo.firmaEsito = firma;
        nodo.dataset.esito = esito?.tipo ?? '';
        if (esito?.tipo === 'attesa') mostraAttesa(nodo, esito.testo);
        else mostraEsito(nodo, esito?.testo ?? '', { errore: esito?.tipo === 'errore' });
    }

    contenutoDettaglio(dati) {
        const { id, stato } = dati;
        const revocato = stato === 'REVOCATO';
        const corpo = [
            fattiPannello([[dati.ruolo === 'OPT' ? 'building' : 'people', ruolo(dati, true)], ['pin', comuniAccount(dati)],
                ['mail', dati.email]]),
            riquadroStato(dati, this.adesso()),
            dati.ruolo === 'OPT' ? datiPannello([['Referente', dati.referente], ['Telefono del referente', dati.referenteTelefono]])
                : null,
            datiPannello([['Creato da', dati.creatoDa], ['Creato il', data(dati.creatoIl) && GIORNO_ANNO.format(data(dati.creatoIl))]])
        ];
        if (!revocato) {
            if (dati.ruolo === 'OPT') corpo.push(this.sezioneAnagrafica);
            corpo.push(this.sezioneEmail, rigaAzione('Revoca l’accesso', 'L’account non potrà più entrare. Puoi riattivarlo dopo.',
                this.pulsanteAzione('Revoca', 'btn-ghost btn-ghost-danger btn-sm', id, 'revoca')));
        }
        corpo.push(this.esitoDettaglio);
        const piede = [];
        if (revocato) {
            piede.push(this.pulsanteAzione('Riattiva l’accesso', 'btn-primary', id, 'riattivazione'));
        } else if (stato === 'IN_ATTESA_DI_ATTIVAZIONE') {
            piede.push(this.pulsanteAzione('Rinvia il link di attivazione', 'btn-primary', id, 'reinvio', 'mail'));
        }
        this.scriviEsito(this.esitoDettaglio, id);
        return { titolo: dati.nome, corpo: corpo.filter(Boolean), piede };
    }

    pulsanteAzione(testo, classe, id, tipo, nomeIcona) {
        return Object.assign(bottone(testo, classe, () => this.esegui(id, tipo), nomeIcona), { disabled: this.inCorso(id) });
    }

    /** Ridisegna il dettaglio aperto solo se è cambiato qualcosa: così il focus resta dov'è. */
    aggiornaDettaglio() {
        if (!this.dettaglio.aperto || !this.idAperto) return;
        const dati = this.datiAttuali(this.idAperto);
        if (!dati) return;
        this.datiAperti = dati;
        this.scriviEsito(this.esitoDettaglio, this.idAperto);
        const firma = JSON.stringify([dati, this.inCorso(this.idAperto)]);
        if (firma === this.firmaAperta) return;
        this.firmaAperta = firma;
        this.dettaglio.aggiorna(this.contenutoDettaglio(dati));
    }

    apriDettaglio(id, pulsante) {
        const dati = this.datiAttuali(id);
        if (!dati) return;
        if (this.idAperto !== id) {
            this.moduloEmail.chiudi();
            this.moduloAnagrafica.chiudi();
        }
        this.idAperto = id;
        this.datiAperti = dati;
        this.firmaAperta = JSON.stringify([dati, this.inCorso(id)]);
        this.dettaglio.apri({ ...this.contenutoDettaglio(dati), origine: pulsante });
    }

    dopoChiusura() {
        const pulsante = this.pulsanteDi(this.idAperto);
        pulsante?.removeAttribute('aria-current');
        this.idAperto = null;
        this.datiAperti = null;
        this.moduloEmail.chiudi();
        this.moduloAnagrafica.chiudi();
        const attivo = document.activeElement;
        if (!attivo || attivo === document.body || this.dettaglio.elemento?.contains?.(attivo)) {
            (pulsante ?? this.controlloStabile())?.focus();
        }
    }

    sincronizza(id) {
        this.aggiornaRiga(id);
        if (id === this.idAperto) this.aggiornaDettaglio();
    }

    impostaEsito(id, tipo, testo) {
        this.esitiAccount.set(id, { tipo, testo });
        this.sincronizza(id);
    }

    // Una nuova azione toglie le conferme riuscite degli altri account: restano solo errori e operazioni in corso.
    avviaAzione(id, tipo) {
        for (const [altro, esito] of this.esitiAccount) {
            if (altro !== id && esito.tipo === 'ok') this.esitiAccount.delete(altro);
        }
        this.azioniInCorso.set(id, tipo);
        this.impostaEsito(id, 'attesa', AZIONI[tipo].inCorso);
    }

    /**
     * Rinvio del link, revoca o riattivazione di un account, dopo la conferma. Un account già revocato accetta solo
     * la riattivazione; pagina e conteggi si rileggono in sottofondo, e con un filtro per stato la riga può uscirne.
     */
    async esegui(id, tipo) {
        const azione = AZIONI[tipo];
        const bloccata = () => this.inCorso(id) || (tipo !== 'riattivazione' && this.revocheConfermate.has(id));
        const dati = this.datiAttuali(id);
        if (!dati || bloccata()) return;
        if (!await this.conferma(azione.conferma(dati)) || bloccata()) return;
        this.avviaAzione(id, tipo);
        try {
            const esito = await api(`/api/${risorsa(dati)}/${encodeURIComponent(id)}/${azione.percorso}`, { method: 'POST' });
            this.azioniInCorso.delete(id);
            const tono = this.registraRiuscita(id, tipo, esito);
            this.impostaEsito(id, tono, tipo === 'revoca' && tono === 'ok' ? '' : esito?.messaggio || azione.riuscita(dati));
            void this.aggiornaAccountBanco();
        } catch (causa) {
            this.azioniInCorso.delete(id);
            this.impostaEsito(id, 'errore', messaggioCausa(causa, azione.errore));
        }
    }

    /** Applica ai dati mostrati l'esito di un'azione riuscita e dice con che tono annunciarlo. */
    registraRiuscita(id, tipo, esito) {
        if (tipo === 'revoca') this.revocheConfermate.add(id);
        if (tipo !== 'riattivazione') return 'ok';
        this.revocheConfermate.delete(id);
        const attuali = this.datiAttuali(id);
        if (attuali && esito?.stato) {
            attuali.stato = esito.stato;
            delete attuali.conservatoFino;
            delete attuali.profiloConservato;
        }
        return esito?.erroreInvio ? 'errore' : 'ok';
    }

    dopoCambioAnagrafica(id, esito) {
        const dati = this.datiAttuali(id);
        if (dati && esito?.nome) Object.assign(dati, { nome: esito.nome, comune: esito.comune, comuneCodice: esito.comuneCodice });
        // Il pannello mostra già i nuovi dati: il testo serve solo se la sede dell'organizzazione non vale più.
        this.impostaEsito(id, 'ok', esito?.sedeCancellata ? esito.messaggio : '');
        void this.aggiornaAccountBanco();
    }

    dopoCambioEmail(id, esito) {
        const dati = this.datiAttuali(id);
        if (dati && esito?.email) dati.email = esito.email;
        this.impostaEsito(id, esito?.erroreInvio ? 'errore' : 'ok', esito?.messaggio || 'Email di accesso aggiornata.');
        void this.aggiornaAccountBanco();
    }
}

/**
 * Collega l'elenco Account del Banco: righe compatte che aprono il dettaglio in un pannello laterale, dove stanno le
 * azioni (rinvio del link, revoca, riattivazione, cambio email, denominazione e comune di un'OPT). Le pagine arrivano da {@code GET /api/utenze/account}:
 * la prima quando il server segue già la pagina, le altre da sole quando un account cambia, anche se lo attiva chi
 * ha ricevuto il link o lo cambia un altro account del Banco. Revoche, reinvii ed esiti restano allineati anche quando
 * una rilettura sostituisce le righe o arriva in ritardo.
 *
 * @param {HTMLElement | null} utenti contenitore dell'elenco
 * @returns {() => Promise<void>} rilegge la pagina mostrata, per chi crea o importa account
 */
export function collegaElencoAccountBanco(
    utenti,
    {
        conferma = confermaOperazione,
        leggiAccount = leggiPaginaAccount,
        aggiornaOfferte = () => aggiornaOptOfferteBanco(),
        adesso = () => new Date(),
        segui = iscrivi,
        collegaComune
    } = {}
) {
    if (!utenti) return async () => {};
    const vista = new VistaAccountBanco(utenti, { conferma, leggiAccount, aggiornaOfferte, adesso, collegaComune });
    segui('utenze', occasione => vista.elenco.aggiorna(occasione), {
        primaLettura: ({ rilancia } = {}) => vista.elenco.carica(false, { rilancia })
    });
    return vista.aggiornaAccountBanco;
}
