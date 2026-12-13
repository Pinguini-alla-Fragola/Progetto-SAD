import { el } from './dom.js';
import { icona } from './monitoraggio-dom.js';
import { formattaNumero, leggiDecimale, scriviDecimale } from './scheda-voci.js';

/** Al massimo tante voci, come accetta il server. */
const MASSIMO_VOCI = 50;
const GIA_SCELTA = 'già nella scheda';
const ERRORE_ORE = 'Usa un numero, per esempio 126,5.';

/** Il nome del controllo di una voce, con la sua posizione come negli errori del server («figure[1].ore»). */
export const nomeFigura = indice => `figura-${indice}`;
export const nomeOre = indice => `ore-${indice}`;

function opzione(testo, valore) {
    const nodo = el('option', testo);
    nodo.value = valore;
    return nodo;
}

/** Un campo con l'etichetta che sul computer sta nell'intestazione delle colonne e sul telefono sopra il campo. */
function campo(classe, etichetta, controllo) {
    const nodo = el('label', null, `campo ${classe}`);
    nodo.append(el('span', etichetta, 'sr-only sr-telefono'), controllo);
    return nodo;
}

/**
 * Voci «figura professionale e ore» della scheda dell'operatore. Si parte senza voci e se ne aggiunge una per ogni
 * figura in cui si è lavorato nel trimestre, con le sue ore; le ore del trimestre sono la loro somma. Una figura già
 * scelta resta nell'elenco delle altre voci, spenta, con «già nella scheda». Le figure da scegliere arrivano con il
 * modulo, nell'ordine del Banco: le attive e quelle che la scheda inviata dichiara già.
 *
 * I controlli si chiamano figura-N e ore-N, con N la posizione della voce come negli errori del server: togliendo una
 * voce le successive si rinumerano. Le voci tolte si tengono da parte e si riusano, con il loro menu già pronto.
 */
export class VociFigure {

    /**
     * @param {HTMLElement} sezione il gruppo «Figure professionali e ore» del modulo
     * @param {{cambiate?: () => void}} [opzioni] chiamata quando chi compila aggiunge o toglie una voce
     */
    constructor(sezione, { cambiate = () => {} } = {}) {
        const nodo = nome => sezione.querySelector(`[data-${nome}]`);
        this.nodi = {
            vuote: nodo('voci-vuote'), aiuto: nodo('voci-aiuto'), intestazione: nodo('voci-intestazione'),
            elenco: nodo('voci'), piede: nodo('voci-piede'), totale: nodo('ore-totale')
        };
        this.aggiungi = [...sezione.querySelectorAll('[data-aggiungi-figura]')];
        this.cambiate = cambiate;
        this.figure = [];
        this.righe = [];
        this.riserva = [];
        for (const pulsante of this.aggiungi) pulsante.addEventListener('click', () => this.nuova());
    }

    /**
     * Mostra le figure da scegliere e le voci di una scheda: quelle inviate, o nessuna per una scheda nuova.
     *
     * @param {Array<{id: string, nome: string}>} figure le figure del modulo
     * @param {Array<{figura: string, nome: string, ore: number}>} [dichiarate] le voci della scheda inviata
     */
    mostra(figure, dichiarate = []) {
        this.figure = [...figure];
        // Una figura dichiarata che l'elenco non ha più resta leggibile, con il nome che ha nella scheda.
        for (const { figura, nome } of dichiarate) {
            if (!this.figure.some(({ id }) => id === figura)) this.figure.push({ id: figura, nome, attiva: false });
        }
        while (this.righe.length) this.accantona(this.righe.at(-1));
        for (const { figura, ore } of dichiarate) {
            const riga = this.riga();
            riga.select.value = figura;
            riga.ore.value = scriviDecimale(ore);
        }
        this.aggiorna();
    }

    /** Le voci nella forma del server, con gli errori di formato delle ore (stesse chiavi del server). */
    leggi() {
        const errori = {};
        const figure = this.righe.map(({ select, ore }, indice) => {
            const valore = leggiDecimale(ore.value);
            if (Number.isNaN(valore)) errori[`figure[${indice}].ore`] = ERRORE_ORE;
            return { figura: select.value || null, ore: valore };
        });
        return { figure, errori };
    }

    /** Somma delle ore, figure spente nelle altre voci, testo dei pulsanti e vista vuota, dopo ogni cambio. */
    aggiorna() {
        const scelte = this.righe.map(({ select }) => select.value);
        this.righe.forEach(({ select, togli }, indice) => {
            for (const voce of select.options) {
                if (!voce.value) continue;
                const altrove = scelte.some((valore, altra) => altra !== indice && valore === voce.value);
                if (altrove) voce.dataset.descrizione = GIA_SCELTA;
                else delete voce.dataset.descrizione;
                if (voce.disabled !== altrove) voce.disabled = altrove;
            }
            const nome = this.figure.find(({ id }) => id === select.value)?.nome;
            togli.setAttribute('aria-label', nome ? `Togli la voce ${nome}` : 'Togli la voce');
        });
        const ore = this.righe.map(({ ore: campoOre }) => leggiDecimale(campoOre.value)).filter(Number.isFinite);
        const totale = Math.round(ore.reduce((somma, valore) => somma + valore * 100, 0)) / 100;
        this.nodi.totale.textContent = formattaNumero(totale);
        const vuota = this.righe.length === 0;
        this.nodi.vuote.hidden = !vuota;
        for (const nome of ['aiuto', 'intestazione', 'elenco', 'piede']) this.nodi[nome].hidden = vuota;
        const piena = this.righe.length >= Math.min(this.figure.length, MASSIMO_VOCI);
        for (const pulsante of this.aggiungi) pulsante.disabled = piena;
    }

    /** «Aggiungi una figura»: una voce nuova, con il fuoco sulla scelta della figura. */
    nuova() {
        if (this.righe.length >= Math.min(this.figure.length, MASSIMO_VOCI)) return;
        const { select } = this.riga();
        this.aggiorna();
        this.cambiate();
        // Il menu di PICUS prende il posto del <select> appena entra nella pagina: il fuoco gli arriva dopo.
        queueMicrotask(() => select.focus());
    }

    /** Toglie una voce e porta il fuoco sulla voce che ne prende il posto, o su «Aggiungi una figura». */
    togli(riga) {
        const indice = this.righe.indexOf(riga);
        if (indice < 0) return;
        this.accantona(riga);
        this.aggiorna();
        this.cambiate();
        const vicina = this.righe[indice] ?? this.righe[indice - 1];
        (vicina?.select ?? this.aggiungi.find(pulsante => !pulsante.parentElement?.hidden))?.focus();
    }

    /** Una voce in fondo, vuota, con le figure del modulo: riusata dalla riserva se ce n'è una. */
    riga() {
        const riga = this.riserva.pop() ?? this.costruisci();
        riga.select.replaceChildren(opzione('Scegli', ''),
            ...this.figure.map(({ id, nome }) => opzione(nome, id)));
        riga.select.value = '';
        riga.ore.value = '';
        this.righe.push(riga);
        this.nodi.elenco.append(riga.nodo);
        this.rinumera();
        return riga;
    }

    costruisci() {
        const nodo = el('li', null, 'voce-figura');
        const select = el('select', null, 'form-control');
        const ore = el('input', null, 'form-control');
        Object.assign(ore, { type: 'text', inputMode: 'decimal', autocomplete: 'off', placeholder: '0' });
        const unita = el('span', null, 'con-unita');
        const simbolo = el('span', 'ore');
        simbolo.setAttribute('aria-hidden', 'true');
        unita.append(ore, simbolo);
        const togli = el('button', null, 'togli');
        togli.type = 'button';
        togli.append(icona('close'));
        nodo.append(campo('campo-figura', 'Figura professionale', select), campo('campo-ore', 'Ore', unita), togli);
        const riga = { nodo, select, ore, togli };
        togli.addEventListener('click', () => this.togli(riga));
        return riga;
    }

    accantona(riga) {
        this.righe.splice(this.righe.indexOf(riga), 1);
        riga.nodo.remove();
        for (const controllo of [riga.select, riga.ore]) controllo.removeAttribute('aria-invalid');
        for (const errore of riga.nodo.querySelectorAll('.picus-errore')) errore.remove();
        this.riserva.push(riga);
        this.rinumera();
    }

    rinumera() {
        this.righe.forEach(({ select, ore }, indice) => {
            select.name = nomeFigura(indice);
            ore.name = nomeOre(indice);
        });
    }
}
