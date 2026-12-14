import { iscrivi } from './aggiornamenti.js';
import { api } from './area-client.js';
import { collegaLevaImpostazione, leggiAOgniApertura, seguiImpostazioni } from './apertura-impostazioni.js';
import { confermaOperazione } from './conferma.js';
import { el, elSvg, pulsante } from './dom.js';
import { EVENTI, pubblica } from './eventi-area.js';
import { messaggioErrore, mostraEsito, mostraErroriForm, pulisciErroriForm } from './esiti-form.js';
import { quandoAParole } from './formato-data.js';

const BASE = '/api/assistenti/impostazioni';

/** Ruoli con la loro levetta: gli identificativi dei nodi finiscono con il suffisso. */
export const RUOLI_ASSISTENTI = Object.freeze([['BANCO', 'banco'], ['OPT', 'opt'], ['OPERATORE', 'operatore']]);

/** Come si chiama ciascun ruolo nelle frasi. */
export const NOMI_RUOLI = Object.freeze({ BANCO: 'Banco', OPT: 'OPT', OPERATORE: 'Operatore' });

/** {@return «1 assistente collegato», «3 assistenti collegati» o «nessun assistente collegato»} */
export function contaCollegati(numero) {
    if (!numero) return 'nessun assistente collegato';
    return numero === 1 ? '1 assistente collegato' : `${numero} assistenti collegati`;
}

/**
 * {@return lo stato di un ruolo sotto la sua riga, con il numero di assistenti collegati se si conosce}
 *
 * @param {{attivi: boolean}} ruolo impostazione del ruolo
 * @param {number|null} [collegati] assistenti collegati agli account del ruolo; null se non ancora letti
 */
export function descriviRuoloAssistenti({ attivi }, collegati = null) {
    if (attivi) return collegati == null ? 'Accesi' : `Accesi · ${contaCollegati(collegati)}`;
    if (!collegati) return 'Spenti · nessuno può collegarne uno';
    return `Spenti · ${contaCollegati(collegati)}, che non ricevono risposte`;
}

/** {@return la riga sotto un assistente ammesso: sito, se il nome è diverso, e collegati} */
export function descriviAmmesso({ host, nome, collegati }) {
    const quanti = collegati ? `${collegati} ${collegati === 1 ? 'collegato' : 'collegati'}` : 'nessuno collegato';
    return [nome && nome !== host ? host : null, quanti].filter(Boolean).map(parte => ` · ${parte}`).join('');
}

/** {@return il nome con cui mostrare un assistente: quello del suo documento o, se manca, il sito} */
export const nomeAssistente = ({ nome, host }) => nome || host;

function icona(nome) {
    const svg = elSvg('svg', { class: 'icon' });
    svg.append(elSvg('use', { href: '/img/icons.svg#' + nome }));
    const segno = el('span', null, 'assistente-segno');
    segno.setAttribute('aria-hidden', 'true');
    segno.append(svg);
    return segno;
}

/**
 * Collega la scheda «Assistenti AI» delle impostazioni del Banco: i tentativi di collegamento da decidere, una levetta
 * per ruolo con il numero di collegati, gli assistenti ammessi con la loro levetta e «Ammetti un altro assistente», e
 * dove si confermano le azioni. Il riepilogo si legge a ogni apertura e si segue quando lo cambia un altro account.
 *
 * @param {object} [dipendenze] sostituibili nei test
 * @param {typeof iscrivi} [dipendenze.segui] iscrizione agli aggiornamenti
 * @param {typeof api} [dipendenze.chiama] chiamata all'API
 * @param {typeof confermaOperazione} [dipendenze.conferma] dialog di conferma
 * @param {Document} [dipendenze.documento] pagina con la scheda
 * @param {() => number} [dipendenze.adesso] istante attuale, in millisecondi
 */
export function initAssistentiBanco({
    segui = iscrivi, chiama = api, conferma = confermaOperazione, documento = globalThis.document,
    adesso = () => Date.now()
} = {}) {
    const byId = id => documento.getElementById(id);
    const pannello = byId('impostazioni-assistenti');
    if (!pannello) return undefined;
    const scheda = new SchedaAssistenti({ pannello, byId, segui, chiama, conferma, documento, adesso });
    const letture = RUOLI_ASSISTENTI.map(([ruolo, suffisso]) => collegaLevaImpostazione({
        pannello,
        endpoint: `${BASE}/ruoli/${ruolo}`,
        nodi: { leva: byId(`leva-assistenti-${suffisso}`), riprova: byId(`riprova-assistenti-${suffisso}`),
            esito: byId('assistenti-esito') },
        accesa: ({ attivi }) => attivi,
        corpo: (attivi, versioneRecord) => ({ attivi, versioneRecord }),
        mostra: letta => scheda.mostraRuolo(ruolo, letta),
        nascondi: () => scheda.mostraRuolo(ruolo, null),
        segui
    }));
    return Promise.all([...letture, scheda.avvia()]);
}

/** Tutto ciò che nella scheda viene dal riepilogo: tentativi, collegati per ruolo, ammessi, conferma. */
class SchedaAssistenti {
    turno = 0;
    /** Impostazione di ciascun ruolo, come l'ha letta la sua levetta. */
    ruoli = new Map();
    /** Assistenti collegati per ruolo, dal riepilogo. */
    collegati = new Map();
    conferma = null;

    constructor({ pannello, byId, segui, chiama, conferma, documento, adesso }) {
        Object.assign(this, { pannello, byId, segui, chiama, chiediConferma: conferma, documento, adesso });
        this.nodi = {
            stato: byId('assistenti-riepilogo-stato'), riprova: byId('riprova-riepilogo-assistenti'),
            tentativi: byId('tentativi-assistenti'), elencoTentativi: byId('tentativi-assistenti-elenco'),
            esitoTentativi: byId('tentativi-assistenti-esito'),
            ammessi: byId('ammessi-assistenti'), ammessiVuoto: byId('ammessi-assistenti-vuoto'),
            esitoAmmessi: byId('ammessi-assistenti-esito'), modulo: byId('modulo-dominio-assistenti'),
            scelta: byId('conferma-assistenti'), esitoConferma: byId('conferma-assistenti-esito')
        };
    }

    avvia() {
        const { nodi } = this;
        nodi.riprova.addEventListener('click', () => void this.leggi());
        nodi.modulo.addEventListener('submit', evento => this.ammettiSito(evento));
        nodi.scelta.addEventListener('change', evento => this.salvaConferma(evento.target));
        seguiImpostazioni(this.pannello, occasione => this.leggi({ automatica: true, ...occasione }), this.segui);
        return leggiAOgniApertura(this.pannello, () => this.leggi(), this.documento);
    }

    async leggi({ automatica = false } = {}) {
        const { nodi } = this;
        const mio = ++this.turno;
        if (!automatica) {
            nodi.riprova.hidden = true;
            mostraEsito(nodi.stato, '');
        }
        try {
            const riepilogo = await this.chiama(`${BASE}/riepilogo`, { condividi: false, sblocco: true, automatica });
            if (mio === this.turno) this.disegna(riepilogo);
        } catch (causa) {
            if (mio !== this.turno || automatica) return;
            nodi.ammessi.removeAttribute('aria-busy');
            nodi.riprova.hidden = false;
            mostraEsito(nodi.stato, messaggioErrore(causa, { rete: 'Riprova a caricare gli assistenti.' }), { errore: true });
        }
    }

    disegna({ ruoli = [], ammessi = [], tentativi = [], conferma = null }) {
        this.collegati = new Map(ruoli.map(({ ruolo, collegati }) => [ruolo, collegati ?? 0]));
        for (const ruolo of ruoli) this.mostraRuolo(ruolo.ruolo, this.ruoli.get(ruolo.ruolo) ?? ruolo);
        this.disegnaTentativi(tentativi);
        this.disegnaAmmessi(ammessi);
        if (conferma) this.mostraConferma(conferma);
    }

    /** Stato sotto la levetta del ruolo: acceso o spento, quanti collegati e «vedi chi» per vederli nei Logs. */
    mostraRuolo(ruolo, letta) {
        const stato = this.byId(`stato-assistenti-${RUOLI_ASSISTENTI.find(([codice]) => codice === ruolo)?.[1]}`);
        if (!stato) return;
        if (!letta) {
            this.ruoli.delete(ruolo);
            stato.replaceChildren();
            return;
        }
        this.ruoli.set(ruolo, letta);
        const collegati = this.collegati.has(ruolo) ? this.collegati.get(ruolo) : null;
        stato.replaceChildren(descriviRuoloAssistenti(letta, collegati));
        stato.dataset.tono = letta.attivi ? 'ok' : '';
        if (!collegati) return;
        const vedi = el('a', 'vedi chi');
        vedi.href = '?vista=assistenti-collegati#impostazioni';
        vedi.setAttribute('aria-label', `Vedi chi ha collegato un assistente con il ruolo ${NOMI_RUOLI[ruolo]}`);
        vedi.addEventListener('click', evento => {
            evento.preventDefault();
            this.vediCollegati(ruolo);
        });
        stato.append(' · ', vedi);
    }

    /** Apre Logs › Assistenti collegati filtrata sul ruolo. */
    vediCollegati(ruolo) {
        pubblica(EVENTI.ASSISTENTI_COLLEGATI_RUOLO, { ruolo }, this.documento);
        this.documento.querySelector('[role="tab"][data-vista="assistenti-collegati"]')?.click();
    }

    disegnaTentativi(tentativi) {
        const { nodi } = this;
        nodi.tentativi.hidden = tentativi.length === 0;
        nodi.elencoTentativi.replaceChildren(...tentativi.map(tentativo => this.rigaTentativo(tentativo)));
    }

    rigaTentativo(tentativo) {
        const nome = nomeAssistente(tentativo);
        const riga = el('li', null, 'bloccato');
        riga.dataset.tentativo = tentativo.id;
        const testo = el('div');
        const frase = el('p');
        frase.append(el('strong', tentativo.account?.nome ?? 'Un account'), ' ha provato a collegare ', el('strong', nome),
            ', che non è tra gli assistenti ammessi.');
        const meta = [quandoAParole(tentativo.tentatoIl, this.adesso()), `sito ${tentativo.host}`];
        if (tentativo.ruolo && NOMI_RUOLI[tentativo.ruolo]) meta.push(NOMI_RUOLI[tentativo.ruolo]);
        const quando = meta.join(' · ');
        testo.append(frase, el('p', quando.charAt(0).toUpperCase() + quando.slice(1), 'picus-meta'));
        const comandi = el('div', null, 'azione-comandi');
        const ammetti = pulsante('Ammetti', () => this.decidiTentativo(tentativo, 'ammissione', comandi), 'btn btn-primary btn-sm');
        ammetti.setAttribute('aria-label', `Ammetti ${nome}`);
        const ignora = pulsante('Ignora', () => this.decidiTentativo(tentativo, 'rifiuto', comandi), 'btn btn-ghost btn-sm');
        ignora.setAttribute('aria-label', `Ignora ${nome}`);
        comandi.append(ammetti, ignora);
        riga.append(icona('shield'), testo, comandi);
        return riga;
    }

    /** «Ammetti» o «Ignora» un tentativo: il server risponde con il riepilogo aggiornato. */
    async decidiTentativo(tentativo, passo, comandi) {
        const { nodi } = this;
        const pulsanti = [...comandi.querySelectorAll('button')];
        if (pulsanti.some(pulsanteTentativo => pulsanteTentativo.disabled)) return;
        for (const pulsanteTentativo of pulsanti) pulsanteTentativo.disabled = true;
        const mio = ++this.turno;
        const nome = nomeAssistente(tentativo);
        try {
            const riepilogo = await this.chiama(`${BASE}/tentativi/${encodeURIComponent(tentativo.id)}/${passo}`,
                { method: 'POST', sblocco: true });
            if (mio === this.turno) this.disegna(riepilogo);
            mostraEsito(nodi.esitoTentativi, passo === 'ammissione'
                ? `${nome} ora è tra gli assistenti ammessi. ${tentativo.account?.nome ?? 'Chi ci ha provato'} può riprovare a collegarlo.`
                : `Ignorato. ${nome} resta fuori.`);
            nodi.esitoTentativi.focus?.();
        } catch (causa) {
            for (const pulsanteTentativo of pulsanti) pulsanteTentativo.disabled = false;
            mostraEsito(nodi.esitoTentativi, messaggioErrore(causa, { rete: 'Riprova.', preferisciServerSu409: true }),
                { errore: true });
        }
    }

    disegnaAmmessi(ammessi) {
        const { nodi } = this;
        nodi.ammessi.replaceChildren(...ammessi.map((ammesso, indice) => this.rigaAmmesso(ammesso, indice)));
        nodi.ammessi.removeAttribute('aria-busy');
        nodi.ammessiVuoto.hidden = ammessi.length > 0;
    }

    rigaAmmesso(ammesso, indice) {
        const riga = el('li', null, 'ammessi-riga');
        riga.dataset.host = ammesso.host;
        const id = `assistente-ammesso-${indice}`;
        const nome = el('strong', nomeAssistente(ammesso));
        nome.id = id;
        const testo = el('span');
        testo.append(nome, el('span', descriviAmmesso(ammesso), 'picus-meta'));
        const leva = el('button', null, 'leva');
        leva.type = 'button';
        leva.setAttribute('role', 'switch');
        leva.setAttribute('aria-checked', String(Boolean(ammesso.attivo)));
        leva.setAttribute('aria-labelledby', id);
        leva.addEventListener('click', () => this.cambiaAmmesso(ammesso, riga, leva));
        riga.append(icona('assistente'), testo, leva);
        return riga;
    }

    /**
     * Accende o spegne un assistente ammesso. Spegnerne uno con assistenti collegati chiede conferma, perché si
     * fermano subito; accenderlo no.
     */
    async cambiaAmmesso(ammesso, riga, leva) {
        if (leva.disabled) return;
        const { nodi } = this;
        const nome = nomeAssistente(ammesso);
        const accendere = !ammesso.attivo;
        if (!accendere && ammesso.collegati > 0 && !await this.chiediConferma({
            titolo: `Spegnere ${nome}?`,
            testo: `${contaCollegati(ammesso.collegati).replace(/^./, iniziale => iniziale.toUpperCase())} smettono subito di ricevere risposte. Puoi riaccenderlo quando vuoi.`,
            azione: 'Spegni',
            pericolo: true
        })) return;
        leva.disabled = true;
        leva.setAttribute('aria-busy', 'true');
        try {
            const aggiornato = await this.chiama(`${BASE}/ammessi/${encodeURIComponent(ammesso.host)}`,
                { method: 'PUT', sblocco: true, body: { attivo: accendere } });
            Object.assign(ammesso, aggiornato);
            leva.setAttribute('aria-checked', String(Boolean(ammesso.attivo)));
            riga.querySelector('.picus-meta').textContent = descriviAmmesso(ammesso);
            mostraEsito(nodi.esitoAmmessi, ammesso.attivo ? `${nome} è acceso.` : `${nome} è spento.`);
        } catch (causa) {
            mostraEsito(nodi.esitoAmmessi, messaggioErrore(causa, { rete: 'Riprova.', preferisciServerSu409: true }),
                { errore: true });
        } finally {
            leva.disabled = false;
            leva.removeAttribute('aria-busy');
        }
    }

    /** «Ammetti un altro assistente»: il sito scritto a mano; la risposta è l'elenco degli ammessi aggiornato. */
    async ammettiSito(evento) {
        evento.preventDefault();
        const { nodi } = this;
        const modulo = nodi.modulo;
        pulisciErroriForm(modulo);
        mostraEsito(nodi.esitoAmmessi, '');
        const campo = modulo.elements.namedItem('dominio');
        const invio = modulo.querySelector('button[type="submit"]');
        const dominio = campo.value.trim();
        if (!dominio) {
            mostraErroriForm(modulo, { dominio: 'Scrivi il sito dell’assistente, per esempio assistente.example.' });
            return;
        }
        invio.disabled = true;
        const mio = ++this.turno;
        try {
            const ammessi = await this.chiama(`${BASE}/domini`, { method: 'POST', sblocco: true, body: { dominio } });
            if (mio === this.turno) this.disegnaAmmessi(ammessi);
            modulo.reset();
            mostraEsito(nodi.esitoAmmessi, `${dominio} è ammesso.`);
        } catch (causa) {
            if (causa?.campi?.dominio) mostraErroriForm(modulo, causa.campi);
            else mostraEsito(nodi.esitoAmmessi, messaggioErrore(causa, { rete: 'Riprova.' }), { errore: true });
        } finally {
            invio.disabled = false;
        }
    }

    mostraConferma(conferma) {
        const { scelta } = this.nodi;
        this.conferma = conferma;
        for (const scelto of scelta.querySelectorAll('input[type="radio"]')) scelto.checked = scelto.value === conferma.modalita;
        scelta.disabled = false;
    }

    /** Salva dove si confermano le azioni con la revisione letta; un 409 mostra la scelta in vigore e lo dice. */
    async salvaConferma(scelto) {
        const { nodi } = this;
        if (!this.conferma || scelto?.value === this.conferma.modalita) return;
        nodi.scelta.disabled = true;
        mostraEsito(nodi.esitoConferma, '');
        try {
            const salvata = await this.chiama(`${BASE}/conferma`, { method: 'PUT', sblocco: true,
                body: { modalita: scelto.value, versioneRecord: this.conferma.versioneRecord } });
            this.mostraConferma(salvata);
            mostraEsito(nodi.esitoConferma, salvata.modalita === 'PICUS'
                ? 'Da ora ogni azione si conferma in PICUS.'
                : 'Da ora le azioni si confermano nella chat, quando l’assistente può farlo.');
        } catch (causa) {
            if (causa?.stato === 409) {
                await this.leggi();
                mostraEsito(nodi.esitoConferma, 'Un altro account del Banco ha cambiato l’impostazione nel frattempo: '
                    + 'ora vedi quella in vigore. Se serve, ripeti la scelta.');
            } else {
                this.mostraConferma(this.conferma);
                mostraEsito(nodi.esitoConferma, messaggioErrore(causa, { rete: 'Riprova.' }), { errore: true });
            }
        }
    }
}
