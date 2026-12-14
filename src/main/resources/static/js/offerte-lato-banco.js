/** Offerte OPT lato Banco: consultazione dell'offerta di ciascuna organizzazione (#167). */
import { iscrivi } from './aggiornamenti.js';
import { api } from './area-client.js';
import { leggiElenco, ricordaElenco } from './catalogo-condiviso.js';
import { renderList, listRow } from './list-view.js';
import { leggiRubrica, rubricaPerId } from './rubrica-banco.js';
import { el } from './dom.js';
import { riepilogoOrari } from './orari-offerta.js';
import { mostraEsito, mostraErroriForm, pulisciErroriForm } from './esiti-form.js';
import { descrizioneModalita, risolviEtichettaMisura, risolviMisureSconosciute, URL_RUBRICA_OPT } from './offerte-comune.js';
import { LetturaRecente } from './lettura-recente.js';
import { ripiega } from './registro-errori.js';
import { EVENTI, ascolta, pubblica } from './eventi-area.js';

/** Scheda del catalogo che mostra le offerte: le organizzazioni si leggono quando diventa visibile. */
const PANNELLO_OFFERTE = 'catalogo-view-offerte';
const ERRORE_RUBRICA = 'Impossibile leggere l’elenco delle organizzazioni. Riprova tra poco.';

/** {@return voce della scelta delle organizzazioni: il nome, con riferimento, revoca e id per gli omonimi} */
function opzioneOpt(opt) {
    const dettagli = [];
    if (opt.riferimento) dettagli.push(opt.riferimento);
    if (opt.stato === 'REVOCATO') dettagli.push('Account revocato');
    if (opt.omonimo) dettagli.push(`ID ${opt.id}`);
    const opzione = new Option(dettagli.length ? `${opt.nome} · ${dettagli.join(' · ')}` : opt.nome, opt.id);
    opzione.dataset.nome = opt.nome;
    opzione.dataset.riferimento = dettagli.join(' · ');
    return opzione;
}

/** {@return organizzazioni della rubrica in ordine di nome, poi di id} */
function ordinePerNome(rubrica) {
    return [...rubrica.values()].sort((a, b) =>
        a.nome.localeCompare(b.nome, 'it', { sensitivity: 'base' }) || a.id.localeCompare(b.id));
}

/** {@return una cella con etichetta e valore della riga dell'offerta} */
function cella(etichetta, valore) {
    const nodo = el('div', null, 'account-cell');
    nodo.append(el('span', etichetta, 'cell-label'), valore);
    return nodo;
}

/** {@return riga dell'offerta di una OPT: misura, modalità dichiarata e stato in catalogo} */
function rigaOfferta(voce, catalogo) {
    const info = risolviEtichettaMisura(voce.misuraId, catalogo);
    const modalita = descrizioneModalita(voce.tramiteProfessionista);
    const stato = info.attiva ? 'Attiva' : 'Disattivata';
    const nodo = el('article', null, 'offerta-voce');
    const misura = el('div', null, 'offerta-misura');
    misura.append(el('span', info.codice, 'misura-codice'), el('strong', info.nome));
    const dettaglio = el('div', null, 'misura-identita');
    dettaglio.append(misura, riepilogoOrari(voce.fasce, { vuoto: 'Orari da completare' }));
    nodo.append(dettaglio, cella('Modalità dichiarata', el('span', modalita)),
        cella('Stato in catalogo', el('span', stato, 'badge-stato ' + (info.attiva ? 'badge-confermata' : 'badge-annullata'))));
    return listRow(nodo, { text: `${info.titolo} ${modalita} ${stato}`, data: voce });
}

/** {@return esito della consultazione: quante misure ha dichiarato l'organizzazione} */
function riepilogoOfferta(nome, quante) {
    if (quante === 0) return `Nessuna misura dichiarata da ${nome}.`;
    return `${nome}: ${quante} ${quante === 1 ? 'misura dichiarata' : 'misure dichiarate'}.`;
}

/**
 * Consultazione dell'offerta di un'organizzazione dal Banco. Le misure seguono il catalogo letto o modificato dal Banco
 * nella stessa pagina e le organizzazioni seguono ogni cambiamento delle OPT. Dopo ogni nuovo elenco delle
 * organizzazioni lo pubblica per chi lo riprende.
 */
class OffertaLatoBanco {
    constructor(form, lista, segui) {
        this.form = form;
        this.lista = lista;
        this.segui = segui;
        /** Offerta mostrata, per ridisegnarla quando cambia il catalogo. */
        this.mostrata = null;
        this.rubricaLetta = false;
        this.sceltaOpt = form.elements.optId;
        this.invio = form.querySelector('button[type="submit"]');
        this.esito = form.querySelector('.picus-esito');
        this.catalogo = new Map();
        this.catalogoCaricato = false;
        this.letture = new LetturaRecente();
        // Senza la rubrica la scelta resta com'era e chi consulta le offerte lo sa: niente elenco parziale.
        this.rubricaNonLetta = false;
    }

    applicaCatalogo(misure) {
        if (!Array.isArray(misure)) return;
        this.catalogo.clear();
        for (const misura of misure) this.catalogo.set(String(misura.id), misura);
        this.catalogoCaricato = true;
        // Nomi e stati delle misure dell'offerta mostrata seguono il catalogo appena letto.
        if (this.mostrata && !this.lista.hidden) this.mostraOfferta(this.mostrata.elenco, this.mostrata.nome);
    }

    /** Riempie la scelta delle organizzazioni tenendo quella scelta, se c'è ancora. */
    popolaSceltaOpt(voci) {
        const { sceltaOpt } = this;
        if (!sceltaOpt) return;
        const rubrica = rubricaPerId(voci);
        const selezionata = String(sceltaOpt.value || '');
        const ordinate = ordinePerNome(rubrica);
        sceltaOpt.replaceChildren(new Option('Seleziona un’organizzazione', ''), ...ordinate.map(opzioneOpt));
        if (selezionata && rubrica.has(selezionata)) sceltaOpt.value = selezionata;
        pubblica(EVENTI.OPT_OFFERTE_ELENCATE, sceltaOpt);
    }

    /** Con {@code automatica} la lettura è una di quelle che la pagina fa da sola (#441) e non mostra errori. */
    async aggiornaOpt(vociServer = null, { automatica = false } = {}) {
        let voci = vociServer;
        if (!Array.isArray(voci)) {
            try {
                voci = await leggiRubrica('OPT', automatica ? url => api(url, { automatica }) : undefined);
            } catch (causa) {
                if (automatica) throw causa;
                this.rubricaNonLetta = true;
                mostraEsito(this.esito, ERRORE_RUBRICA, { errore: true, mostraLogin: causa?.stato === 401 });
                throw causa;
            }
            ricordaElenco(URL_RUBRICA_OPT, voci);
        }
        if (this.rubricaNonLetta) mostraEsito(this.esito, '');
        this.rubricaNonLetta = false;
        this.rubricaLetta = true;
        this.popolaSceltaOpt(voci);
    }

    svuotaLista() {
        this.mostrata = null;
        this.lista.hidden = true;
        this.lista.replaceChildren();
    }

    /** Offerta dell'organizzazione e, se il catalogo non è ancora arrivato, le misure: vale solo l'ultima lettura. */
    async leggiOfferta(optId, lettura, automatica = false) {
        const [offerte, misure] = await Promise.all([
            api(`/api/catalogo/offerte-opt/${encodeURIComponent(optId)}`, { signal: lettura.signal, automatica }),
            this.catalogoCaricato
                ? null
                : leggiElenco('/api/catalogo/misure/tutte').catch(ripiega('Catalogo delle misure non disponibile', () => null))
        ]);
        if (misure) this.applicaCatalogo(misure);
        const elenco = Array.isArray(offerte) ? offerte : [];
        await risolviMisureSconosciute(elenco, this.catalogo);
        return elenco;
    }

    mostraOfferta(elenco, nome) {
        this.mostrata = { elenco, nome };
        this.lista.hidden = false;
        renderList(this.lista, elenco.map(voce => rigaOfferta(voce, this.catalogo)), {
            searchLabel: 'Cerca nell’offerta',
            placeholder: 'Misura o modalità',
            columns: ['Misura', 'Erogazione', 'Stato'],
            empty: 'Nessuna misura attualmente dichiarata dall’organizzazione selezionata.'
        });
        mostraEsito(this.esito, riepilogoOfferta(nome, elenco.length));
    }

    async caricaOfferta(optId) {
        const lettura = this.letture.avvia();
        pulisciErroriForm(this.form);
        this.svuotaLista();
        if (!optId) {
            mostraErroriForm(this.form, { optId: 'Seleziona un’organizzazione per consultarne l’offerta.' });
            return;
        }
        const nome = this.sceltaOpt.options[this.sceltaOpt.selectedIndex]?.textContent || optId;
        if (this.invio) this.invio.disabled = true;
        mostraEsito(this.esito, `Caricamento offerta di ${nome}…`);
        try {
            const elenco = await this.leggiOfferta(optId, lettura);
            if (lettura.attuale()) this.mostraOfferta(elenco, nome);
        } catch (causa) {
            if (!lettura.attuale()) return;
            mostraEsito(this.esito, causa?.message || 'Impossibile consultare l’offerta selezionata.', {
                errore: true,
                mostraLogin: causa?.stato === 401
            });
        } finally {
            if (this.invio && lettura.attuale()) this.invio.disabled = false;
        }
    }

    /**
     * Rilettura automatica dell'offerta mostrata (#441), quando l'OPT la cambia: senza messaggi di caricamento e, se
     * non riesce, con l'offerta di prima ancora in vista.
     */
    async rileggiOfferta({ automatica = false, rilancia = false } = {}) {
        const optId = this.sceltaOpt?.value;
        if (!optId || !this.mostrata) return;
        const lettura = this.letture.avvia();
        const nome = this.mostrata.nome;
        try {
            const elenco = await this.leggiOfferta(optId, lettura, automatica);
            if (lettura.attuale() && this.mostrata) this.mostraOfferta(elenco, nome);
        } catch (causa) {
            if (lettura.attuale() && rilancia) throw causa;
        }
    }

    cambiaOpt() {
        this.letture.annulla();
        pulisciErroriForm(this.form);
        if (this.sceltaOpt.value) {
            void this.caricaOfferta(this.sceltaOpt.value);
            return;
        }
        mostraEsito(this.esito, '');
        this.svuotaLista();
    }

    collega() {
        ascolta(EVENTI.MISURE_AGGIORNATE, misure => this.applicaCatalogo(misure));
        this.sceltaOpt?.addEventListener('change', () => this.cambiaOpt());
        this.form.addEventListener('submit', evento => {
            evento.preventDefault();
            return this.caricaOfferta(this.sceltaOpt?.value || '');
        });
        const rileggiOpt = voci => this.aggiornaOpt(voci).catch(ripiega('Elenco delle organizzazioni non aggiornato'));
        ascolta(EVENTI.OPT_AGGIORNATE, rileggiOpt);
        // Le organizzazioni non arrivano con la pagina: si leggono quando la scheda delle offerte diventa visibile.
        ascolta(EVENTI.SCHEDA_MOSTRATA, scheda => {
            if (scheda?.pannello?.id === PANNELLO_OFFERTE) void rileggiOpt();
        });
        // Un'OPT cambia la sua offerta: si rilegge quella mostrata. Un account nuovo o cambiato: le organizzazioni,
        // se la scheda le ha già lette (#441).
        this.segui('catalogo', occasione => this.rileggiOfferta(occasione));
        this.segui('utenze', ({ automatica, rilancia } = {}) => {
            if (!this.rubricaLetta) return undefined;
            return this.aggiornaOpt(null, { automatica }).catch(causa => {
                if (rilancia) throw causa;
            });
        });
    }
}

/**
 * Collega la consultazione delle offerte delle OPT nella dashboard del Banco, una volta sola.
 *
 * @param {{segui?: typeof iscrivi}} [dipendenze] iscrizione agli aggiornamenti, sostituibile nei test
 */
export function initOfferteLatoBanco({ segui = iscrivi } = {}) {
    const form = document.getElementById('consulta-offerta');
    const lista = document.getElementById('offerta-banco');
    if (!form || !lista || form.dataset?.offertaBancoAttiva === 'true') return;
    if (form.dataset) form.dataset.offertaBancoAttiva = 'true';
    new OffertaLatoBanco(form, lista, segui).collega();
}
