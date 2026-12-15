import { iscrivi } from './aggiornamenti.js';
import { api } from './area-client.js';
import { conAttesa, inAttesa } from './attesa-pulsante.js';
import { el, elSvg, pulsante } from './dom.js';
import { EVENTI, EVENTO_AZIONI_ASSISTENTI, ascolta } from './eventi-area.js';
import { messaggioErrore, mostraEsito } from './esiti-form.js';
import { formattaOra, quandoAParole } from './formato-data.js';

/** Assistenti e azioni da confermare dell'account che usa la pagina. */
export const API_ACCOUNT_ASSISTENTI = '/api/assistenti/account';
/** Il timer più lungo che i browser accettano: una scadenza più lontana si ricontrolla alla prossima lettura. */
const ATTESA_MASSIMA = 2 ** 31 - 1;

/** {@return l'indirizzo dell'API che conferma («conferma») o annulla («annullamento») un'azione} */
export const indirizzoDecisione = (id, passo) => `/api/assistenti/azioni/${encodeURIComponent(id)}/${passo}`;

/** {@return l'indirizzo dell'API di un collegamento dell'account} */
export const indirizzoCollegamento = id => `/api/assistenti/collegamenti/${encodeURIComponent(id)}`;

/** {@return se l'azione aspetta ancora una scelta: senza esito e non scaduta} */
export function azioneInAttesa(azione, adesso = Date.now()) {
    return !azione.esito && Date.parse(azione.scadeIl) > adesso;
}

/** {@return la riga sotto un'azione da confermare, senza la scadenza: riepilogo, assistente e ora} */
export function descriviAzione({ riepilogo, assistente, preparataIl }) {
    return [riepilogo, `preparata da ${assistente} alle ${formattaOra(preparataIl)}`].filter(Boolean).join(' · ');
}

/** {@return cosa può fare un assistente collegato, in una frase} */
export const descriviPermessi = ({ azioni }) => azioni
    ? 'Legge i dati del tuo ruolo e prepara azioni che confermi tu.'
    : 'Legge i dati del tuo ruolo.';

/** {@return quando l'assistente ha chiamato l'ultima volta; se non l'ha ancora fatto, quando è stato collegato} */
export function descriviUso({ ultimoUsoIl, collegatoIl }, adesso = Date.now()) {
    return ultimoUsoIl
        ? `Usato ${quandoAParole(ultimoUsoIl, adesso)}`
        : `Collegato ${quandoAParole(collegatoIl, adesso)}, non ancora usato`;
}

/** Testi di un'azione conclusa, per come si è conclusa. */
const CONCLUSIONI = Object.freeze({
    fatta: messaggio => `${messaggio || 'Fatto.'} L’assistente lo saprà alla prossima domanda.`,
    annullata: () => 'Annullata: non è cambiato nulla.',
    scaduta: () => 'Scaduta: non è partita.',
    chiusa: messaggio => messaggio || 'L’azione non si può più confermare.'
});

/** Un errore con una risposta del server che chiude l'azione (scaduta, già conclusa, non riuscita, non trovata). */
const chiudeLAzione = causa => Boolean(causa?.stato) && ![401, 403, 429].includes(causa.stato);

function icona(nome) {
    const svg = elSvg('svg', { class: 'icon' });
    svg.append(elSvg('use', { href: '/img/icons.svg#' + nome }));
    return svg;
}

function segno(nome) {
    const nodo = el('span', null, 'assistente-segno');
    nodo.setAttribute('aria-hidden', 'true');
    nodo.append(icona(nome));
    return nodo;
}

/**
 * Collega ogni blocco «Assistenti AI» dell'account della pagina (frammento assistenti-account): la scheda del profilo
 * di OPT e operatori e «Il tuo assistente» nelle impostazioni del Banco. I dati si leggono ogni volta che il blocco
 * diventa visibile, quando arriva una notifica (un'azione appena preparata) e dopo una scelta fatta dal centro
 * notifiche.
 *
 * @param {object} [dipendenze] sostituibili nei test
 * @param {Document} [dipendenze.documento] pagina con i blocchi
 * @param {typeof api} [dipendenze.chiama] chiamata all'API
 * @param {typeof iscrivi} [dipendenze.segui] iscrizione agli aggiornamenti automatici
 * @param {{writeText: (testo: string) => Promise<void>}} [dipendenze.appunti] appunti del sistema
 * @param {() => number} [dipendenze.adesso] l'istante attuale, in millisecondi
 * @returns {Promise<unknown>} le prime letture dei blocchi già visibili
 */
export function avviaAssistentiAccount({
    documento = globalThis.document, chiama = api, segui = iscrivi, appunti = globalThis.navigator?.clipboard,
    adesso = () => Date.now()
} = {}) {
    const blocchi = [...documento.querySelectorAll('[data-assistenti-account]')];
    return Promise.all(blocchi.map(radice => new BloccoAssistenti(radice, { documento, chiama, segui, appunti, adesso })
        .avvia()));
}

/** Un blocco «Assistenti AI» dell'account: lettura, disegno e comandi. */
class BloccoAssistenti {
    /** Numero dell'ultima lettura: vale solo la risposta di quella. */
    turno = 0;
    /** Se il blocco era visibile all'ultimo controllo. */
    visto = false;
    /** Scelte o scollegamenti in corso: una rilettura automatica non ridisegna sotto chi sta scegliendo. */
    occupato = 0;
    indirizzo = '';
    /** Azioni concluse da qui, che restano in elenco con il loro esito fino a una nuova pagina. */
    concluse = new Map();
    timer = null;

    constructor(radice, { documento, chiama, segui, appunti, adesso }) {
        Object.assign(this, { radice, documento, chiama, segui, appunti, adesso });
        this.completo = radice.dataset.modo !== 'compatto';
        const parte = selettore => radice.querySelector(selettore);
        this.parti = {
            spento: parte('[data-assistenti-spento]'), stato: parte('[data-assistenti-stato]'),
            riprova: parte('[data-assistenti-riprova]'), attesa: parte('[data-assistenti-attesa]'),
            azioni: parte('[data-azioni-elenco]'), esitoAzioni: parte('[data-azioni-esito]'),
            passi: parte('[data-assistenti-passi]'), collegati: parte('[data-assistenti-collegati]'),
            elenco: parte('[data-collegati-elenco]'), esitoCollegati: parte('[data-collegati-esito]'),
            propri: parte('[data-assistenti-propri]')
        };
    }

    avvia() {
        const { documento, radice, parti } = this;
        radice.addEventListener('click', evento => {
            const copia = evento.target.closest?.('[data-copia]');
            if (copia) void this.copia(copia);
        });
        parti.riprova?.addEventListener('click', () => void this.leggi());
        for (const nome of [EVENTI.SEZIONE_MOSTRATA, EVENTI.SCHEDA_MOSTRATA]) {
            ascolta(nome, () => this.controlla(), { documento });
        }
        // Le impostazioni del Banco si riaprono: si rilegge come a ogni nuova apertura.
        ascolta(EVENTI.IMPOSTAZIONI_SBLOCCATE, () => {
            this.visto = false;
            return this.controlla();
        }, { documento });
        documento.addEventListener(EVENTO_AZIONI_ASSISTENTI, () => this.rileggiSeVisibile({ automatica: true }));
        // Un'azione appena preparata arriva come notifica.
        this.segui('notifiche', occasione => this.rileggiSeVisibile(occasione));
        return this.controlla() ?? Promise.resolve();
    }

    visibile() {
        const { radice } = this;
        return !radice.closest('.area-panel')?.hidden && !radice.closest('[data-impostazioni-contenuto]')?.hidden
            && !radice.closest('[role="tabpanel"]')?.hidden;
    }

    /** Legge quando il blocco diventa visibile; nascosto, segna che la prossima volta va riletto. */
    controlla() {
        const ora = this.visibile();
        const appena = ora && !this.visto;
        this.visto = ora;
        return appena ? this.leggi() : undefined;
    }

    rileggiSeVisibile({ automatica = false } = {}) {
        if (!this.visibile()) {
            this.visto = false;
            return undefined;
        }
        return this.leggi({ automatica });
    }

    async leggi({ automatica = false } = {}) {
        const { parti } = this;
        if (automatica && this.occupato) return;
        const mio = ++this.turno;
        if (!automatica) {
            parti.riprova.hidden = true;
            if (!this.letto) mostraEsito(parti.stato, 'Caricamento degli assistenti…');
        }
        try {
            const dati = await this.chiama(API_ACCOUNT_ASSISTENTI, { condividi: false, automatica });
            if (mio !== this.turno || (automatica && this.occupato)) return;
            this.letto = true;
            mostraEsito(parti.stato, '');
            this.disegna(dati);
        } catch (causa) {
            if (mio !== this.turno || automatica) return;
            mostraEsito(parti.stato, messaggioErrore(causa, { rete: 'Riprova a caricare gli assistenti.' }),
                { errore: true, mostraLogin: causa?.stato === 401 });
            parti.riprova.hidden = false;
        }
    }

    disegna({ attivi, indirizzo, collegati = [], daConfermare = [] }) {
        const { parti, radice } = this;
        this.indirizzo = indirizzo ?? '';
        for (const nodo of radice.querySelectorAll('[data-indirizzo]')) nodo.textContent = this.indirizzo;
        parti.spento.hidden = attivi !== false;
        this.disegnaAzioni(daConfermare);
        if (this.completo) {
            parti.passi.hidden = collegati.length > 0;
            parti.collegati.hidden = collegati.length === 0;
            parti.elenco.replaceChildren(...collegati.map(collegato => this.rigaCollegato(collegato)));
        } else if (parti.propri) {
            parti.propri.hidden = collegati.length === 0;
            parti.propri.textContent = collegati.length
                ? `Collegati al tuo account: ${collegati.map(({ nome }) => nome).join(', ')}. Li scolleghi da Logs › Assistenti collegati.`
                : '';
        }
    }

    /** Le azioni da confermare, poi quelle concluse da qui che il server non elenca più. */
    disegnaAzioni(daConfermare) {
        const { parti } = this;
        const presenti = new Set(daConfermare.map(({ id }) => String(id)));
        const righe = daConfermare.map(azione => this.concluse.has(String(azione.id))
            ? this.rigaConclusa(azione, this.concluse.get(String(azione.id)))
            : this.rigaAzione(azione));
        for (const [id, conclusa] of this.concluse) {
            if (!presenti.has(id)) righe.push(this.rigaConclusa(conclusa.azione, conclusa));
        }
        parti.azioni.replaceChildren(...righe);
        parti.attesa.hidden = righe.length === 0;
        this.programmaScadenza(daConfermare);
    }

    rigaAzione(azione) {
        const riga = el('li', null, 'azione-riga');
        riga.dataset.azione = azione.id;
        if (!azioneInAttesa(azione, this.adesso())) {
            return this.rigaConclusa(azione, { stato: 'scaduta', testo: CONCLUSIONI.scaduta() });
        }
        const testo = el('div');
        const meta = el('p', descriviAzione(azione) + ' · ', 'picus-meta');
        meta.append(el('span', `scade alle ${formattaOra(azione.scadeIl)}`, 'scade'));
        testo.append(el('strong', azione.etichetta), meta);
        const comandi = el('div', null, 'azione-comandi');
        if (azione.completa) {
            const completa = el('a', 'Completa e conferma', 'btn btn-secondary btn-sm');
            completa.href = azione.pagina ?? `/assistenti/azioni/${encodeURIComponent(azione.id)}`;
            completa.setAttribute('aria-label', `Completa e conferma: ${azione.etichetta}`);
            comandi.append(completa);
        } else {
            const conferma = pulsante('Conferma', () => this.decidi(azione, riga, 'conferma'), 'btn btn-primary btn-sm');
            conferma.setAttribute('aria-label', `Conferma: ${azione.etichetta}`);
            comandi.append(conferma);
        }
        const annulla = pulsante('Annulla', () => this.decidi(azione, riga, 'annullamento'), 'btn btn-ghost btn-sm');
        annulla.setAttribute('aria-label', `Annulla: ${azione.etichetta}`);
        comandi.append(annulla);
        riga.append(segno(azione.completa ? 'calendar' : 'clock'), testo, comandi);
        return riga;
    }

    rigaConclusa(azione, { stato, testo }) {
        const riga = el('li', null, 'azione-riga');
        riga.dataset.azione = azione.id;
        riga.toggleAttribute(stato === 'fatta' ? 'data-fatta' : 'data-annullata', true);
        riga.tabIndex = -1;
        const corpo = el('div');
        corpo.append(el('strong', azione.etichetta), el('p', testo, 'picus-meta'));
        riga.append(segno(stato === 'fatta' ? 'check' : 'close'), corpo, el('div', null, 'azione-comandi'));
        return riga;
    }

    /** Sostituisce la riga di un'azione con la sua conclusione e la ricorda per le prossime letture. */
    concludi(azione, riga, stato, testo) {
        const conclusa = { azione, stato, testo };
        this.concluse.set(String(azione.id), conclusa);
        const nuova = this.rigaConclusa(azione, conclusa);
        if (riga.parentElement === this.parti.azioni) {
            this.parti.azioni.replaceChildren(...[...this.parti.azioni.children].map(figlio => figlio === riga ? nuova : figlio));
        }
        return nuova;
    }

    /** Conferma o annulla un'azione; una risposta che chiude l'azione la conclude comunque, con il testo del server. */
    async decidi(azione, riga, passo) {
        const { parti } = this;
        const comandi = [...riga.querySelectorAll('button, a')];
        if (comandi.some(comando => comando.getAttribute('aria-disabled') === 'true')) return;
        for (const comando of comandi) comando.setAttribute('aria-disabled', 'true');
        this.occupato += 1;
        parti.esitoAzioni.classList.remove('sr-only');
        mostraEsito(parti.esitoAzioni, '');
        let conclusa = null;
        try {
            const risposta = await this.chiama(indirizzoDecisione(azione.id, passo), { method: 'POST' });
            const stato = passo === 'conferma' ? 'fatta' : 'annullata';
            conclusa = this.concludi(azione, riga, stato, CONCLUSIONI[stato](risposta?.messaggio));
        } catch (causa) {
            if (chiudeLAzione(causa)) {
                conclusa = this.concludi(azione, riga, 'chiusa', CONCLUSIONI.chiusa(causa.messaggioServer));
            } else {
                for (const comando of comandi) comando.removeAttribute('aria-disabled');
                mostraEsito(parti.esitoAzioni, messaggioErrore(causa, { rete: 'Riprova.' }),
                    { errore: true, mostraLogin: causa?.stato === 401 });
            }
        } finally {
            this.occupato -= 1;
        }
        if (!conclusa) return;
        // L'esito si vede nella riga; per i lettori di schermo lo ripete lo stato, nascosto.
        parti.esitoAzioni.classList.add('sr-only');
        mostraEsito(parti.esitoAzioni, conclusa.querySelector('.picus-meta').textContent);
        conclusa.focus();
        // Il server ha segnato la notifica dell'azione come letta: la campanella rilegge il contatore.
        this.documento.dispatchEvent(new CustomEvent('notifiche:lette'));
    }

    /** Alla prima scadenza le azioni scadute diventano «Scaduta», senza aspettare una nuova lettura. */
    programmaScadenza(azioni) {
        clearTimeout(this.timer);
        const scadenze = azioni.filter(azione => !this.concluse.has(String(azione.id)) && azioneInAttesa(azione, this.adesso()))
            .map(({ scadeIl }) => Date.parse(scadeIl));
        if (!scadenze.length) return;
        const attesa = Math.min(ATTESA_MASSIMA, Math.max(0, Math.min(...scadenze) - this.adesso()) + 250);
        this.timer = setTimeout(() => this.segnaScadute(azioni), attesa);
        this.timer?.unref?.();
    }

    segnaScadute(azioni) {
        const adesso = this.adesso();
        for (const riga of [...this.parti.azioni.children]) {
            const azione = azioni.find(({ id }) => String(id) === String(riga.dataset.azione));
            if (!azione || this.concluse.has(String(azione.id)) || azioneInAttesa(azione, adesso)) continue;
            if (!riga.querySelector('.azione-comandi')?.children.length) continue;
            this.concludi(azione, riga, 'scaduta', CONCLUSIONI.scaduta());
        }
        this.programmaScadenza(azioni);
    }

    rigaCollegato(collegato) {
        const riga = el('li', null, 'assistenti-riga');
        riga.dataset.collegamento = collegato.id;
        const testo = el('span', null, 'assistenti-testo');
        testo.append(el('strong', collegato.nome), el('span', descriviPermessi(collegato), 'assistenti-fa'),
            el('span', descriviUso(collegato, this.adesso()), 'picus-meta'));
        const azioni = el('span', null, 'assistenti-azioni');
        const scollega = pulsante('Scollega', () => this.chiediScollega(collegato, riga, azioni, scollega),
            'btn btn-ghost btn-ghost-danger btn-sm');
        scollega.setAttribute('aria-label', `Scollega ${collegato.nome}`);
        azioni.append(scollega);
        riga.append(segno('assistente'), testo, azioni);
        return riga;
    }

    /** «Scollega» chiede conferma nella riga stessa; «Annulla» rimette il pulsante. */
    chiediScollega(collegato, riga, azioni, scollega) {
        this.occupato += 1;
        const ripristina = () => {
            azioni.className = 'assistenti-azioni';
            azioni.replaceChildren(scollega);
        };
        const no = pulsante('Annulla', () => {
            this.occupato -= 1;
            ripristina();
            scollega.focus();
        }, 'btn btn-ghost btn-sm');
        const si = pulsante('Scollega', () => this.scollega(collegato, riga, { si, no, ripristina, scollega }),
            'btn btn-danger btn-sm');
        si.setAttribute('aria-label', `Conferma: scollega ${collegato.nome}`);
        azioni.className = 'assistenti-azioni scollega-conferma';
        azioni.replaceChildren(el('span', `Scollegare ${collegato.nome}?`), si, no);
        si.focus();
    }

    async scollega(collegato, riga, { si, no, ripristina, scollega }) {
        if (si.disabled) return;
        si.disabled = true;
        no.disabled = true;
        const { esitoCollegati } = this.parti;
        try {
            await this.chiama(indirizzoCollegamento(collegato.id), { method: 'DELETE' });
            riga.dataset.scollegato = '';
            riga.querySelector('.picus-meta').textContent = 'Scollegato adesso.';
            riga.querySelector('.assistenti-fa')?.remove();
            riga.querySelector('.assistenti-azioni').replaceChildren();
            riga.tabIndex = -1;
            riga.focus();
            mostraEsito(esitoCollegati, `${collegato.nome} è scollegato.`);
        } catch (causa) {
            ripristina();
            scollega.focus();
            mostraEsito(esitoCollegati, messaggioErrore(causa, { rete: 'Riprova a scollegarlo.' }),
                { errore: true, mostraLogin: causa?.stato === 401 });
        } finally {
            this.occupato -= 1;
        }
    }

    /**
     * «Copia» mette l'indirizzo negli appunti e lo conferma sul pulsante; se il browser non lo permette, lo seleziona
     * per la copia a mano e lo dice accanto al pulsante.
     */
    async copia(pulsanteCopia) {
        const area = pulsanteCopia.closest('[data-copia-area]');
        const esito = area?.querySelector('[data-copia-esito]');
        if (inAttesa(pulsanteCopia)) return;
        mostraEsito(esito, '');
        try {
            await conAttesa(pulsanteCopia, () => {
                if (!this.appunti || !this.indirizzo) throw new Error('Appunti non disponibili');
                return this.appunti.writeText(this.indirizzo);
            }, { fatto: 'Copiato' });
        } catch {
            const codice = area?.querySelector('[data-indirizzo]');
            if (codice) this.documento.getSelection?.()?.selectAllChildren(codice);
            mostraEsito(esito, 'Copia non riuscita: l’indirizzo è selezionato, copialo con la tastiera.', { errore: true });
        }
    }
}
