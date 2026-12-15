import { el } from './dom.js';
import { icona } from './pannello-contenuti.js';

/** Da questa larghezza il pannello affianca l'elenco invece di coprirlo: è la colonna più larga della scrivania. */
export const SCHERMO_AFFIANCATO = '(min-width: 1251px)';

/** Trascinamento verso il basso oltre il quale il foglio del telefono si chiude. */
const SOGLIA_CHIUSURA = 96;

let progressivo = 0;

/**
 * Pannello laterale con il dettaglio di una riga. Sugli schermi larghi affianca l'elenco come colonna, così si
 * scorrono le righe con il dettaglio aperto; più stretto copre l'elenco con lo sfondo velato, e sul telefono è un
 * foglio che sale dal basso e si chiude trascinandolo giù. È un dialog nativo: Esc e la X lo chiudono, quando copre
 * l'elenco anche un clic fuori, e alla chiusura il fuoco torna alla riga che lo ha aperto.
 */
export class PannelloLaterale {
    #dialog;
    #etichetta;
    #etichettaPredefinita;
    #titolo;
    #corpo;
    #contenuto;
    #piede;
    #ospite;
    #schermo;
    #origine = null;
    #onChiusura;
    /** Chiusure fatte solo per cambiare forma: il loro evento «close» arriva più tardi e non va notificato. */
    #chiusureTecniche = 0;
    /** L'ultimo gesto nel pannello è un tocco o un clic, non un tasto: il fuoco torna senza anello. */
    #daPuntatore = false;

    /**
     * @param {object} [opzioni]
     * @param {HTMLElement} [opzioni.ospite] elemento con l'elenco, che il pannello affianca sugli schermi larghi e che
     *     intanto ha la classe «con-pannello». Senza ospite il pannello copre sempre la pagina.
     * @param {string} [opzioni.etichetta] testo piccolo nella testata, per esempio «Avviso di annullamento»
     * @param {string} [opzioni.chiudi] nome accessibile del pulsante di chiusura
     * @param {() => void} [opzioni.onChiusura] chiamata a ogni chiusura, dopo che il fuoco è tornato alla riga
     * @param {Window} [finestra] finestra di cui si segue la larghezza
     */
    constructor({ ospite = null, etichetta = 'Dettaglio', chiudi = 'Chiudi', onChiusura } = {}, finestra = globalThis.window) {
        const id = 'pannello-laterale-' + (++progressivo);
        this.#ospite = ospite;
        this.#onChiusura = onChiusura;
        this.#etichettaPredefinita = etichetta;
        this.#dialog = el('dialog', null, 'pannello-laterale');
        this.#dialog.setAttribute('aria-labelledby', id);
        const maniglia = el('span', null, 'pannello-maniglia');
        maniglia.setAttribute('aria-hidden', 'true');
        const testa = el('div', null, 'pannello-testa');
        this.#etichetta = el('p', etichetta, 'pannello-etichetta');
        const bottone = el('button', null, 'pannello-chiudi');
        bottone.type = 'button';
        bottone.setAttribute('aria-label', chiudi);
        bottone.title = chiudi;
        bottone.append(icona('close'));
        bottone.addEventListener('click', () => this.chiudi());
        testa.append(this.#etichetta, bottone);
        this.#titolo = el('h2', null, 'pannello-titolo');
        this.#titolo.id = id;
        this.#titolo.tabIndex = -1;
        this.#contenuto = el('div', null, 'pannello-contenuto');
        this.#corpo = el('div', null, 'pannello-corpo');
        this.#corpo.append(this.#titolo, this.#contenuto);
        this.#piede = el('div', null, 'pannello-piede');
        this.#dialog.append(maniglia, testa, this.#corpo, this.#piede);
        (ospite ?? globalThis.document.body).append(this.#dialog);

        this.#dialog.addEventListener('close', () => this.#chiuso());
        this.#dialog.addEventListener('pointerdown', () => { this.#daPuntatore = true; });
        this.#dialog.addEventListener('keydown', () => { this.#daPuntatore = false; });
        // Il dialog che affianca l'elenco non è modale: Esc lo chiude solo con questo ascoltatore.
        this.#dialog.addEventListener('keydown', evento => {
            if (evento.key === 'Escape' && !this.#modale) {
                evento.preventDefault();
                this.chiudi();
            }
        });
        this.#dialog.addEventListener('click', evento => {
            if (evento.target === this.#dialog && this.#modale && fuori(this.#dialog, evento)) this.chiudi();
        });
        this.#trascinabile(testa, finestra);
        this.#schermo = ospite ? finestra?.matchMedia?.(SCHERMO_AFFIANCATO) : null;
        this.#schermo?.addEventListener?.('change', () => this.#cambiaModo());
        // Se l'ospite sparisce, per esempio passando a un'altra vista, un dialog modale lascerebbe la pagina inerte.
        if (ospite && globalThis.ResizeObserver) {
            new globalThis.ResizeObserver(() => {
                if (this.aperto && ospite.checkVisibility?.() === false) this.chiudi();
            }).observe(ospite);
        }
    }

    /** @returns {boolean} se il pannello è aperto */
    get aperto() {
        return Boolean(this.#dialog.open);
    }

    /** @returns {HTMLDialogElement} il dialog, per i test e per chi deve misurarlo */
    get elemento() {
        return this.#dialog;
    }

    /**
     * Mostra un dettaglio. Se il pannello è già aperto ne sostituisce il contenuto senza richiuderlo, per esempio
     * passando alla riga successiva.
     *
     * @param {object} contenuto
     * @param {string} contenuto.titolo titolo del dettaglio, che dà il nome al pannello
     * @param {Node[]} [contenuto.corpo] nodi sotto il titolo
     * @param {Node[]} [contenuto.piede] azioni in fondo, per esempio «Apri la richiesta»
     * @param {string} [contenuto.etichetta] testo della testata, se diverso da quello dato al costruttore
     * @param {HTMLElement} [contenuto.origine] riga che apre il dettaglio: è segnata come scelta e riprende il fuoco
     *     alla chiusura. Se manca vale l'elemento con il fuoco.
     */
    apri({ titolo, corpo = [], piede = [], etichetta, origine } = {}) {
        this.#scegli(origine ?? globalThis.document.activeElement);
        this.#riempi({ titolo, corpo, piede, etichetta });
        if (!this.aperto) this.#mostra();
        this.#titolo.focus();
    }

    /**
     * Cambia il contenuto del pannello aperto senza spostare il fuoco, per esempio dopo un'azione del piede. Se
     * l'elemento con il fuoco non c'è più, il fuoco va al titolo.
     *
     * @param {object} contenuto come in {@link apri}, senza origine; ciò che manca resta com'è
     */
    aggiorna({ titolo, corpo, piede, etichetta } = {}) {
        if (!this.aperto) return;
        const attivo = globalThis.document.activeElement;
        this.#riempi({ titolo, corpo, piede, etichetta });
        if (attivo && !attivo.isConnected) this.#titolo.focus();
    }

    /**
     * La riga che ha aperto il dettaglio è stata ridisegnata, per esempio da un aggiornamento automatico dell'elenco:
     * la nuova diventa la riga scelta e riprende il fuoco alla chiusura.
     *
     * @param {HTMLElement} riga riga ridisegnata
     */
    riprendiDa(riga) {
        if (this.aperto) this.#scegli(riga);
    }

    /** Chiude il pannello; il fuoco torna alla riga che lo ha aperto. */
    chiudi() {
        if (this.aperto) this.#dialog.close();
    }

    get #modale() {
        return !this.#ospite || !this.#schermo?.matches;
    }

    #riempi({ titolo, corpo, piede, etichetta }) {
        if (etichetta !== undefined || titolo !== undefined) this.#etichetta.textContent = etichetta ?? this.#etichettaPredefinita;
        if (titolo !== undefined) this.#titolo.textContent = titolo;
        if (corpo !== undefined) this.#contenuto.replaceChildren(...corpo);
        if (piede !== undefined) {
            this.#piede.replaceChildren(...piede);
            this.#piede.hidden = piede.length === 0;
        }
    }

    #mostra() {
        this.#dialog.classList.remove('pannello-trascinato');
        this.#dialog.style?.removeProperty?.('--trascinato');
        if (this.#modale) {
            this.#dialog.showModal();
        } else {
            this.#ospite.classList.add('con-pannello');
            this.#dialog.show();
        }
    }

    #chiuso() {
        if (this.#chiusureTecniche > 0) {
            this.#chiusureTecniche--;
            return;
        }
        this.#ospite?.classList.remove('con-pannello');
        const origine = this.#origine;
        this.#scegli(null);
        const attivo = globalThis.document.activeElement;
        // Safari non dà il fuoco al pulsante toccato ma al primo contenitore focalizzabile, come il pannello della
        // scheda: alla chiusura il dialog lo restituisce a lui, con l'anello attorno a tutto l'elenco. Il fuoco va
        // invece alla riga, e dopo un tocco o un clic senza anello: l'anello resta per chi usa la tastiera.
        const fuocoPerso = !attivo || attivo === globalThis.document.body || this.#dialog.contains(attivo)
            || (Boolean(origine) && attivo !== origine && attivo.contains?.(origine) === true);
        if (origine?.isConnected !== false && fuocoPerso) origine?.focus?.({ focusVisible: !this.#daPuntatore });
        this.#onChiusura?.();
    }

    /** Passando da schermo largo a stretto, o viceversa, il pannello aperto cambia forma senza perdere il contenuto. */
    #cambiaModo() {
        if (!this.aperto) return;
        const attivo = globalThis.document.activeElement;
        // close() accoda l'evento «close», che arriva dopo la riapertura: si conta, così #chiuso lo riconosce.
        this.#chiusureTecniche++;
        this.#dialog.close();
        this.#ospite.classList.remove('con-pannello');
        this.#mostra();
        if (this.#dialog.contains(attivo)) attivo.focus();
        else this.#titolo.focus();
    }

    #scegli(riga) {
        // Un'azione del pannello, come «Successivo», non è una riga: chi la usa indica la riga che apre.
        if (riga && this.#dialog.contains(riga)) return;
        this.#origine?.removeAttribute?.('aria-current');
        this.#origine = riga && riga !== globalThis.document.body ? riga : null;
        if (this.#origine && this.#ospite?.contains(this.#origine)) this.#origine.setAttribute('aria-current', 'true');
    }

    /** Sul telefono il foglio si chiude trascinando giù la testata, come gli altri fogli del sistema. */
    #trascinabile(testa, finestra) {
        let inizio = null;
        const spostamento = evento => Math.max(0, evento.clientY - inizio);
        testa.addEventListener('pointerdown', evento => {
            if (!this.#modale || evento.target.closest?.('button') || !finestra?.matchMedia?.('(max-width: 660px)').matches) return;
            inizio = evento.clientY;
            testa.setPointerCapture?.(evento.pointerId);
            this.#dialog.classList.add('pannello-trascinato');
        });
        testa.addEventListener('pointermove', evento => {
            if (inizio !== null) this.#dialog.style.setProperty('--trascinato', spostamento(evento) + 'px');
        });
        const rilascia = evento => {
            if (inizio === null) return;
            const chiudi = evento.type === 'pointerup' && spostamento(evento) > SOGLIA_CHIUSURA;
            inizio = null;
            this.#dialog.classList.remove('pannello-trascinato');
            this.#dialog.style.removeProperty('--trascinato');
            if (chiudi) this.chiudi();
        };
        testa.addEventListener('pointerup', rilascia);
        testa.addEventListener('pointercancel', rilascia);
    }
}

/**
 * Chiude un dialog modale con un clic sul velo, fuori dal suo riquadro. Conta solo un clic iniziato sul velo: chi
 * seleziona il testo di un campo e rilascia il tasto fuori dal pannello non perde quello che sta scrivendo.
 *
 * @param {HTMLDialogElement} dialog dialog aperto con showModal
 * @param {() => void} chiudi chiusura da eseguire, per esempio la stessa di «Annulla»
 */
export function chiudiConClicSulVelo(dialog, chiudi) {
    let dalVelo = false;
    const sulVelo = evento => evento.target === dialog && fuori(dialog, evento);
    dialog.addEventListener('pointerdown', evento => { dalVelo = sulVelo(evento); });
    dialog.addEventListener('click', evento => {
        if (dalVelo && sulVelo(evento)) chiudi();
        dalVelo = false;
    });
}

/** Un clic sul velo arriva al dialog con le coordinate fuori dal suo riquadro. */
function fuori(dialog, { clientX, clientY }) {
    const riquadro = dialog.getBoundingClientRect();
    return clientX < riquadro.left || clientX > riquadro.right || clientY < riquadro.top || clientY > riquadro.bottom;
}
