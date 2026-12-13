import { api, ErroreHttp } from './area-client.js';
import { impostaOrariCampo } from './campo-data.js';
import { el } from './dom.js';
import { LetturaRecente } from './lettura-recente.js';
import { OrariAppuntamento } from './orari-appuntamento.js';
import { messaggioErrore, mostraErroriForm, mostraEsito, pulisciErroriForm } from './esiti-form.js';
import { formattaDataOra } from './formato-data.js';
import { daIsoAOraDiRoma } from './fuso-roma.js';
import { icona } from './pannello-contenuti.js';

const DI_PARTE = Object.freeze({ BANCO: 'del Banco', EROGATORE: 'dell’erogatore' });
const ALL_ALTRA_PARTE = Object.freeze({ BANCO: 'all’erogatore', EROGATORE: 'al Banco' });
const NON_DISPONIBILI = 'Proposte non disponibili. Ricarica la pagina per riprovare.';
const RILETTA = 'Nel frattempo la proposta è cambiata: ecco quella aggiornata. Rivedila prima di rispondere.';
/** Le preferenze non si possono oscurare adesso: la proposta senza preferenze invece parte. */
const PREFERENZE_NON_REGISTRABILI = 'PREFERENZE_NON_REGISTRABILI';
const SENZA_PREFERENZE = 'Puoi anche inviare la proposta senza preferenze: svuota il campo e riprova.';

export function percorsoProposte(richiestaId) {
    return '/api/richieste/' + encodeURIComponent(richiestaId) + '/proposte';
}

/** La proposta più recente, finché un'altra non la sostituisce. Il server elenca le proposte dalla più recente. */
export function propostaCorrente(trattativa) {
    const [ultima] = trattativa.proposte;
    return ultima && ultima.stato !== 'SUPERATA' ? ultima : null;
}

/** Che cosa manca, visto dalla parte che guarda: l'assenso non è la conferma dell'appuntamento. */
export function statoPerLaParte(proposta, parte) {
    if (proposta.stato === 'ACCETTATA') {
        return parte === 'BANCO' ? 'conferma l’appuntamento per fissarlo' : 'lo fissa il Banco confermandolo';
    }
    if (proposta.autore !== parte) return 'attende la tua risposta';
    return parte === 'BANCO' ? 'in attesa dell’assenso' : 'in attesa della risposta del Banco';
}

/** Frase del prossimo passo nella barra in alto: che cosa deve fare ora chi guarda. */
export function passoPerLaParte(trattativa) {
    const { parte } = trattativa;
    const corrente = propostaCorrente(trattativa);
    const banco = parte === 'BANCO';
    if (!corrente) {
        return banco ? 'Proponi data e luogo all’erogatore, o conferma tu l’appuntamento se vi siete già accordati.'
            : 'Il Banco non ha ancora proposto un appuntamento.';
    }
    if (corrente.stato === 'ACCETTATA') {
        return banco ? 'C’è l’assenso: aggiungi il referente sul posto e conferma l’appuntamento.'
            : 'Assenso registrato: l’appuntamento è fissato quando il Banco lo conferma.';
    }
    if (corrente.autore === parte) {
        return banco ? 'Aspetta l’assenso dell’erogatore, o conferma tu l’appuntamento.' : 'Aspetta la risposta del Banco.';
    }
    return banco ? 'L’erogatore propone una data: dai l’assenso, proponine un’altra o conferma tu l’appuntamento.'
        : 'Il Banco propone un appuntamento: dai l’assenso o proponi un’alternativa.';
}

/** Titolo e nota del lato destro: la proposta da accettare, la propria in attesa o quella già accettata. */
export function testaDaAccettare(trattativa) {
    const corrente = propostaCorrente(trattativa);
    const banco = trattativa.parte === 'BANCO';
    if (!corrente) {
        return { titolo: 'Proposta da accettare',
            nota: banco ? 'Qui arriva la proposta dell’erogatore, se ne invia una.' : 'Qui arriva la proposta del Banco.' };
    }
    if (corrente.stato === 'ACCETTATA') {
        return { titolo: 'Proposta accettata',
            nota: banco ? 'C’è l’assenso: conferma l’appuntamento qui sotto.' : 'Il Banco fissa l’appuntamento confermandolo.' };
    }
    if (corrente.autore === trattativa.parte) {
        return { titolo: 'La tua proposta',
            nota: banco ? 'Aspetta l’assenso dell’erogatore, o conferma tu l’appuntamento qui sotto.' : 'Aspetta la risposta del Banco.' };
    }
    return { titolo: 'Proposta da accettare',
        nota: banco ? 'L’erogatore propone questa data: dai l’assenso per fissarla.' : 'Il Banco propone questa data: dai l’assenso se ti va bene.' };
}

export function etichettaProponi(trattativa) {
    const corrente = propostaCorrente(trattativa);
    if (!corrente) return 'Proponi data e luogo';
    if (corrente.stato === 'ACCETTATA') return 'Proponi un’altra data';
    return corrente.autore === trattativa.parte ? 'Cambia data o luogo' : 'Proponi un’alternativa';
}

/** Corpo del comando: rimanda la revisione letta; il luogo vale solo in presenza, le preferenze se scritte. */
export function corpoProposta(trattativa, { dataOra, luogo, preferenze }) {
    const corpo = { revisione: trattativa.revisione, modalita: trattativa.modalita, dataOra };
    if (trattativa.modalita === 'IN_PRESENZA') corpo.luogo = luogo;
    if (preferenze?.trim()) corpo.preferenze = preferenze;
    return corpo;
}

function autore(proposta, parte) {
    return proposta.autore === parte ? 'La tua proposta' : 'Proposta ' + DI_PARTE[proposta.autore];
}

const FUSO = 'Europe/Rome';
const GIORNO = new Intl.DateTimeFormat('it-IT', { day: 'numeric', timeZone: FUSO });
const MESE = new Intl.DateTimeFormat('it-IT', { month: 'long', year: 'numeric', timeZone: FUSO });
const SETTIMANA = new Intl.DateTimeFormat('it-IT', { weekday: 'long', timeZone: FUSO });
const ORA = new Intl.DateTimeFormat('it-IT', { hour: '2-digit', minute: '2-digit', timeZone: FUSO });
const GIORNO_MESE = new Intl.DateTimeFormat('it-IT', { day: 'numeric', month: 'short', timeZone: FUSO });
const CALENDARIO = new Intl.DateTimeFormat('en-CA', { year: 'numeric', month: '2-digit', day: '2-digit', timeZone: FUSO });
const UN_GIORNO = 86400000;

/** «oggi alle 9:41», «ieri alle 18:02», «il 4 dic alle 11:15»: giorni del calendario di Roma. */
export function quandoRelativo(iso, adesso = new Date()) {
    const istante = new Date(iso ?? '');
    if (Number.isNaN(istante.getTime())) return '';
    const giorni = Math.round((Date.parse(CALENDARIO.format(adesso)) - Date.parse(CALENDARIO.format(istante))) / UN_GIORNO);
    const ora = ORA.format(istante);
    if (giorni === 0) return 'oggi alle ' + ora;
    if (giorni === 1) return 'ieri alle ' + ora;
    return 'il ' + GIORNO_MESE.format(istante) + ' alle ' + ora;
}

/**
 * Matrice del tagliando: giorno della settimana, giorno grande, mese e anno, poi l'ora. Senza una data resta grigia,
 * con «Data da proporre».
 */
function dataBiglietto(iso) {
    const blocco = el('div', null, 'tagliando-matrice');
    const istante = new Date(iso ?? '');
    if (Number.isNaN(istante.getTime())) {
        blocco.classList.add('segnaposto');
        blocco.append(el('span', 'Appuntamento', 'tagliando-settimana'), el('strong', '—', 'tagliando-giorno'),
            el('span', 'Data da proporre', 'tagliando-mese'));
        return blocco;
    }
    const ora = el('span', null, 'tagliando-ora');
    ora.append(icona('clock'), 'ore ' + ORA.format(istante));
    blocco.append(el('span', SETTIMANA.format(istante), 'tagliando-settimana'),
        el('strong', GIORNO.format(istante), 'tagliando-giorno'), el('span', MESE.format(istante), 'tagliando-mese'), ora);
    return blocco;
}

/** «Sede OPT 259, via Toledo 112, Napoli»: la prima parte in evidenza, l'indirizzo sotto. */
function luogoBiglietto(proposta) {
    const luogo = testo => {
        const nodo = el('p', testo, 'tagliando-luogo biglietto-luogo');
        nodo.prepend(icona(proposta.modalita === 'A_DISTANZA' ? 'video' : 'pin'));
        return nodo;
    };
    if (proposta.modalita === 'A_DISTANZA') return [luogo('A distanza')];
    const [nome, ...resto] = (proposta.luogo ?? '').split(', ');
    return [luogo(nome || 'Luogo da indicare'), resto.length ? el('p', resto.join(', '), 'tagliando-indirizzo') : null];
}

/** Bollino in alto nel tagliando: lo stato della proposta in due parole, visto da chi guarda. */
export function bollinoProposta(proposta, parte) {
    if (proposta.stato === 'ACCETTATA') return { testo: 'Assenso dato', tono: 'bollino-ok', segno: 'check' };
    if (proposta.autore !== parte) return { testo: 'Aspetta il tuo assenso', tono: 'bollino-attesa', segno: 'clock' };
    return { testo: 'In attesa di risposta', tono: null, segno: 'clock' };
}

function bollino({ testo, tono, segno }) {
    const nodo = el('span', testo, tono ? 'bollino ' + tono : 'bollino');
    nodo.prepend(icona(segno));
    return nodo;
}

/** Stato della proposta con icona: quando è partita o quando ha avuto l'assenso, e che cosa manca a chi guarda. */
function statoBiglietto(proposta, parte, adesso) {
    const accettata = proposta.stato === 'ACCETTATA';
    const nodo = el('p', null, 'proposta-stato');
    nodo.dataset.stato = proposta.stato;
    const quando = accettata ? 'Assenso ' + quandoRelativo(proposta.accettataIl, adesso)
        : (proposta.autore === parte ? 'Inviata ' : 'Ricevuta ') + quandoRelativo(proposta.propostaIl, adesso);
    const testo = el('span');
    testo.append(el('strong', quando.trim()), ' · ' + statoPerLaParte(proposta, parte));
    nodo.append(icona(accettata ? 'check' : 'clock'), testo);
    return nodo;
}

/**
 * Tagliando della proposta corrente: la matrice con la data e, nel corpo, il bollino dello stato con l'autore, il
 * luogo, le preferenze e quando è partita o ha avuto l'assenso.
 */
export function descriviProposta(proposta, parte, adesso = new Date()) {
    const testa = el('div', null, 'tagliando-testa');
    testa.append(bollino(bollinoProposta(proposta, parte)),
        el('small', autore(proposta, parte) + ' · n. ' + proposta.numero, 'proposta-autore'));
    const corpo = el('div', null, 'tagliando-corpo');
    corpo.append(testa, ...luogoBiglietto(proposta).filter(Boolean));
    if (proposta.preferenze) corpo.append(el('p', 'Preferenze: ' + proposta.preferenze, 'tagliando-testo'));
    corpo.append(statoBiglietto(proposta, parte, adesso));
    return tagliando(proposta.dataOra, corpo, proposta.stato);
}

/** Matrice e corpo del tagliando, dentro un contenitore che non conta nella griglia del tagliando. */
function tagliando(iso, corpo, stato) {
    const nodo = el('div', null, 'proposta');
    if (stato) nodo.dataset.stato = stato;
    nodo.append(dataBiglietto(iso), corpo);
    return nodo;
}

/** Tagliando senza proposta: la matrice grigia e una frase nel corpo. */
function tagliandoVuoto(testo, bollinoVuoto) {
    const corpo = el('div', null, 'tagliando-corpo');
    if (bollinoVuoto) {
        const testa = el('div', null, 'tagliando-testa');
        testa.append(bollino({ testo: bollinoVuoto, tono: null, segno: 'clock' }));
        corpo.append(testa);
    }
    corpo.append(el('p', testo, 'tagliando-testo'));
    return tagliando(null, corpo);
}

function vocePrecedente(proposta, parte) {
    const testo = `n. ${proposta.numero} · ${autore(proposta, parte)} · ${formattaDataOra(proposta.dataOra)}`
        + (proposta.luogo ? ' · ' + proposta.luogo : '');
    return el('li', testo + (proposta.accettataIl ? ' · accettata, poi sostituita' : ' · sostituita'));
}

/**
 * Riporta modalità, data e luogo di una proposta accettata nel modulo di conferma dell'accordo del Banco, che resta
 * l'unico comando che fissa l'appuntamento: il Banco aggiunge solo il referente o il link. L'istante della proposta
 * parte com'è, con i secondi e il fuso: la data e l'ora di Roma da sole non distinguono le due occorrenze dell'ora che
 * si ripete quando torna l'ora solare.
 */
export function riportaNellAccordo(proposta, form) {
    if (!form) return false;
    impostaCampi(form, {
        modalita: proposta.modalita, istante: proposta.dataOra, dataOra: daIsoAOraDiRoma(proposta.dataOra),
        luogo: proposta.luogo
    });
    return true;
}

function impostaCampi(form, valori) {
    for (const [nome, valore] of Object.entries(valori)) {
        const campo = form.elements.namedItem(nome);
        if (campo) campo.value = valore ?? '';
    }
}

/** Che cosa dice la conferma del Banco: con l'assenso mancano solo il referente o il link. */
export function notaAccordo(corrente, accettata) {
    if (accettata) return 'L’erogatore ha dato l’assenso: aggiungi il referente sul posto e conferma.';
    if (corrente && corrente.autore !== 'BANCO') {
        return 'Puoi fissarlo anche senza dare l’assenso alla proposta: per esempio se vi siete già accordati al telefono.';
    }
    return 'Puoi fissarlo quando vuoi, anche senza una proposta accettata: per esempio se vi siete già accordati al telefono.';
}

/** Data e luogo della proposta accettata, che la conferma riprende così come sono. */
function riepilogoAccettata(proposta) {
    const dove = proposta.modalita === 'A_DISTANZA' ? 'A distanza' : (proposta.luogo ?? '');
    const testo = el('span');
    testo.append(el('strong', formattaDataOra(proposta.dataOra)), dove ? ' · ' + dove : '');
    return [icona('calendar'), testo];
}

function pulsante(testo, classe, azione, nomeIcona) {
    const nodo = el('button', testo, 'btn ' + classe);
    nodo.type = 'button';
    if (nomeIcona) nodo.prepend(icona(nomeIcona));
    nodo.addEventListener('click', azione);
    return nodo;
}

/**
 * Sezione «Appuntamento» della pagina di una richiesta. Mostra la proposta corrente nel tagliando, il modulo per
 * proporre e le azioni che il server consente alla parte; per il Banco prepara la conferma dell'accordo, con i dati
 * della proposta accettata o con quelli che scrive. Dopo un conflitto rilegge lo scambio, perché l'altra parte ha appena risposto.
 */
export class ScambioProposte {

    constructor(sezione, richiestaId, { leggi = api, documento = document, adesso = () => new Date() } = {}) {
        const byId = id => documento.getElementById(id);
        this.sezione = sezione;
        this.url = percorsoProposte(richiestaId);
        this.leggi = leggi;
        this.adesso = adesso;
        this.nodi = {
            corrente: byId('proposta-corrente'), azioni: byId('proposte-azioni'), form: byId('form-proposta'),
            legenda: byId('proposta-legenda'), modalita: byId('proposta-modalita'), luogo: byId('proposta-campo-luogo'),
            esito: byId('esito-proposte'), precedenti: byId('proposte-precedenti'), accordo: byId('form-accordo'),
            passo: byId('coordinamento-esito'), titoloLato: byId('titolo-da-accettare'), notaLato: byId('nota-da-accettare')
        };
        this.letturaOrari = new LetturaRecente();
        this.trattativa = null;
        this.compilataPer = undefined;
        this.accordoPer = undefined;
        this.occupato = false;
        this.nodi.form.addEventListener('submit', evento => {
            evento.preventDefault();
            return this.invia();
        });
    }

    /** @returns {Promise<boolean>} se la lettura è riuscita; altrimenti l'errore è già mostrato */
    async rileggi() {
        this.nodi.corrente.setAttribute('aria-busy', 'true');
        try {
            this.mostra(await this.leggi(this.url, { condividi: false }));
            return true;
        } catch (causa) {
            // Se la prima lettura non riesce il tagliando non resta su «Caricamento»; poi resta l'ultimo scambio.
            if (!this.trattativa) this.nodi.corrente.replaceChildren(tagliandoVuoto(NON_DISPONIBILI));
            mostraEsito(this.nodi.esito, messaggioErrore(causa), { errore: true, mostraLogin: causa?.stato === 401 });
            return false;
        } finally {
            this.nodi.corrente.setAttribute('aria-busy', 'false');
        }
    }

    mostra(trattativa) {
        this.trattativa = trattativa;
        this.mostraCorrente();
        this.mostraAzioni();
        this.mostraForm();
        this.mostraAccordo();
        this.mostraPrecedenti();
        void this.aggiornaOrari();
        if (trattativa.aperta && this.nodi.passo) this.nodi.passo.textContent = passoPerLaParte(trattativa);
    }

    /** Una lettura per proposta e accordo. Un errore degli orari lascia operativa la trattativa. */
    async aggiornaOrari() {
        const { form, accordo } = this.nodi;
        const proposta = form.elements.namedItem('dataOra');
        const manuale = accordo?.elements.namedItem('dataOra');
        this.letturaOrari.annulla();
        impostaOrariCampo(proposta, null);
        impostaOrariCampo(manuale, null);
        if (!this.trattativa.aperta || this.sezione.dataset.orariOpt !== 'true') return;
        const campi = [];
        if (!form.hidden) campi.push(proposta);
        if (manuale && propostaCorrente(this.trattativa)?.stato !== 'ACCETTATA') campi.push(manuale);
        if (!campi.length) return;
        const lettura = this.letturaOrari.avvia();
        let orari;
        try {
            const fasce = await this.leggi(this.url + '/orari', { signal: lettura.signal, condividi: false });
            if (fasce === null) return;
            orari = new OrariAppuntamento(fasce, this.adesso);
        } catch {
            orari = new OrariAppuntamento(null, this.adesso);
        } finally {
            this.letturaOrari.conclusa(lettura);
        }
        if (lettura.attuale()) {
            for (const campo of campi) impostaOrariCampo(campo, orari);
        }
    }

    mostraCorrente() {
        const { parte, aperta } = this.trattativa;
        const corrente = propostaCorrente(this.trattativa);
        let contenuto;
        if (!aperta) contenuto = tagliandoVuoto('La richiesta non è più In programmazione: le proposte sono chiuse.');
        else if (corrente) contenuto = descriviProposta(corrente, parte, this.adesso());
        else if (parte === 'BANCO') {
            contenuto = tagliandoVuoto('Nessuna proposta inviata. Proponi data e luogo all’erogatore.', 'Da proporre');
        } else contenuto = tagliandoVuoto('Il Banco non ha ancora proposto un appuntamento.', 'Da concordare');
        this.nodi.corrente.replaceChildren(contenuto);
        const { titolo, nota } = testaDaAccettare(this.trattativa);
        if (this.nodi.titoloLato) this.nodi.titoloLato.textContent = titolo;
        if (this.nodi.notaLato) this.nodi.notaLato.textContent = nota;
    }

    mostraAzioni() {
        const azioni = new Set(this.trattativa.azioni);
        const corrente = propostaCorrente(this.trattativa);
        const pulsanti = [];
        if (azioni.has('ASSENTI') && corrente) {
            pulsanti.push(pulsante('Dai l’assenso', 'btn-primary btn-blocco', () => this.assenti(corrente.numero), 'check'));
        }
        this.nodi.azioni.replaceChildren(...pulsanti);
        this.nodi.azioni.hidden = !pulsanti.length;
    }

    /**
     * Il modulo resta aperto finché la parte può proporre. Si compila con la proposta corrente quando questa cambia:
     * di solito si cambia solo un dettaglio, e quello che si sta scrivendo non si perde a ogni rilettura.
     */
    mostraForm() {
        const { form, legenda, modalita, luogo } = this.nodi;
        const puoProporre = this.trattativa.aperta && this.trattativa.azioni.includes('PROPONI');
        form.hidden = !puoProporre;
        const lato = this.sezione.querySelector?.('.lato-proponi');
        if (lato) lato.hidden = !puoProporre;
        if (!puoProporre) return;
        const corrente = propostaCorrente(this.trattativa);
        const inPresenza = this.trattativa.modalita === 'IN_PRESENZA';
        legenda.textContent = etichettaProponi(this.trattativa);
        modalita.textContent = inPresenza ? '' : 'Incontro a distanza, come prevede l’assegnazione: il luogo non serve.';
        modalita.hidden = inPresenza;
        luogo.hidden = !inPresenza;
        const campoLuogo = form.elements.namedItem('luogo');
        campoLuogo.disabled = !inPresenza;
        campoLuogo.required = inPresenza;
        const data = form.elements.namedItem('dataOra');
        data.min = daIsoAOraDiRoma(this.adesso().toISOString());
        const chiave = corrente ? corrente.numero + ':' + corrente.stato : null;
        if (chiave === this.compilataPer) return;
        this.compilataPer = chiave;
        data.value = daIsoAOraDiRoma(corrente?.dataOra);
        campoLuogo.value = corrente?.luogo ?? '';
        form.elements.namedItem('preferenze').value = '';
        pulisciErroriForm(form);
    }

    /**
     * Conferma dell'accordo del Banco, possibile finché la richiesta è In programmazione, con o senza una proposta
     * accettata. Con l'assenso modalità, data e luogo sono quelli della proposta; senza, il Banco scrive data e luogo
     * concordati fuori dall'app, nella modalità dell'assegnazione. Come nel modulo delle proposte, quello che si sta
     * scrivendo resta a ogni rilettura e si azzera solo quando cambia la proposta accettata o la modalità.
     */
    mostraAccordo() {
        const form = this.nodi.accordo;
        if (!form) return;
        const { aperta, modalita } = this.trattativa;
        const invia = form.querySelector('[type="submit"]');
        form.hidden = !aperta;
        if (!aperta) {
            invia?.setAttribute('aria-disabled', 'true');
            return;
        }
        // La conferma porta la revisione delle proposte mostrate: una proposta arrivata nel frattempo la ferma.
        impostaCampi(form, { revisione: this.trattativa.revisione });
        const byId = id => form.querySelector('#' + id);
        const corrente = propostaCorrente(this.trattativa);
        const accettata = corrente?.stato === 'ACCETTATA' ? corrente : null;
        const remoto = (accettata?.modalita ?? modalita) === 'A_DISTANZA';
        for (const [id, visibile] of [['accordo-referente', !remoto], ['accordo-link', remoto]]) {
            const gruppo = byId(id);
            if (!gruppo) continue;
            gruppo.hidden = !visibile;
            gruppo.disabled = !visibile;
        }
        const quando = byId('accordo-quando');
        if (quando) quando.hidden = Boolean(accettata);
        const campoLuogo = byId('accordo-campo-luogo');
        if (campoLuogo) campoLuogo.hidden = remoto;
        const data = form.elements.namedItem('dataOra');
        if (data) data.min = daIsoAOraDiRoma(this.adesso().toISOString());
        invia?.removeAttribute('aria-disabled');
        const nota = this.sezione.querySelector?.('#accordo-nota') ?? byId('accordo-nota');
        if (nota) nota.textContent = notaAccordo(corrente, accettata);
        const oppure = this.sezione.querySelector?.('.oppure');
        if (oppure) oppure.hidden = Boolean(accettata);
        const dallaProposta = byId('accordo-dalla-proposta');
        if (dallaProposta) {
            dallaProposta.hidden = !accettata;
            dallaProposta.replaceChildren(...(accettata ? riepilogoAccettata(accettata) : []));
        }
        const chiave = accettata ? 'proposta ' + accettata.numero : 'modalità ' + modalita;
        if (chiave === this.accordoPer) return;
        this.accordoPer = chiave;
        if (accettata) riportaNellAccordo(accettata, form);
        else impostaCampi(form, { modalita, istante: '', dataOra: '', luogo: '' });
    }

    mostraPrecedenti() {
        const corrente = propostaCorrente(this.trattativa);
        const precedenti = this.trattativa.proposte.filter(proposta => proposta !== corrente);
        const { precedenti: box } = this.nodi;
        box.querySelector('summary').textContent = `Proposte precedenti (${precedenti.length})`;
        box.querySelector('ol').replaceChildren(...precedenti.map(p => vocePrecedente(p, this.trattativa.parte)));
        box.hidden = !precedenti.length;
    }

    blocca(valore) {
        this.occupato = valore;
        this.nodi.form.querySelector('fieldset').disabled = valore;
        for (const nodo of this.nodi.azioni.querySelectorAll('button')) nodo.disabled = valore;
    }

    invia() {
        const valore = nome => this.nodi.form.elements.namedItem(nome)?.value ?? '';
        const corpo = corpoProposta(this.trattativa,
            { dataOra: valore('dataOra'), luogo: valore('luogo'), preferenze: valore('preferenze') });
        pulisciErroriForm(this.nodi.form);
        return this.esegui(() => this.leggi(this.url, { method: 'POST', body: corpo }),
            'Proposta inviata ' + ALL_ALTRA_PARTE[this.trattativa.parte] + '.');
    }

    assenti(numero) {
        const conferma = this.trattativa.parte === 'BANCO'
            ? 'Assenso registrato. Ora aggiungi il referente e conferma l’appuntamento.'
            : 'Assenso inviato al Banco. L’appuntamento è fissato quando il Banco lo conferma.';
        return this.esegui(() => this.leggi(this.url + '/' + numero + '/assenso', { method: 'POST' }), conferma);
    }

    async esegui(comando, riuscita) {
        if (this.occupato) return;
        this.blocca(true);
        mostraEsito(this.nodi.esito, 'Invio in corso…');
        try {
            this.mostra(await comando());
            mostraEsito(this.nodi.esito, riuscita);
        } catch (causa) {
            await this.errore(causa);
        } finally {
            this.blocca(false);
        }
    }

    async errore(causa) {
        const stato = causa instanceof ErroreHttp ? causa.stato : null;
        if (stato === 400) {
            mostraErroriForm(this.nodi.form, causa.campi);
            mostraEsito(this.nodi.esito, causa.message, { errore: true });
            return;
        }
        if (stato === 409) {
            if (await this.rileggi()) mostraEsito(this.nodi.esito, RILETTA, { errore: true });
            this.sezione.focus?.();
            return;
        }
        if (causa?.codice === PREFERENZE_NON_REGISTRABILI) {
            mostraErroriForm(this.nodi.form, { preferenze: SENZA_PREFERENZE });
            mostraEsito(this.nodi.esito, messaggioErrore(causa), { errore: true });
            return;
        }
        mostraEsito(this.nodi.esito, messaggioErrore(causa), { errore: true, mostraLogin: stato === 401 });
    }
}

/** Avvia la sezione delle proposte, se la pagina la mostra, e legge lo scambio. */
export function collegaProposte(sezione, richiestaId, opzioni) {
    const scambio = new ScambioProposte(sezione, richiestaId, opzioni);
    return scambio.rileggi().then(() => scambio);
}
