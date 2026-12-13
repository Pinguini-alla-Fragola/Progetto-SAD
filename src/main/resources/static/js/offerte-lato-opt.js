/** Offerte OPT lato organizzazione partner: dichiarazione delle misure offerte e loro modalità (#167). */
import { iscrivi } from './aggiornamenti.js';
import { api, ErroreHttp } from './area-client.js';
import { leggiElenco, ricordaElenco } from './catalogo-condiviso.js';
import { renderList, listRow } from './list-view.js';
import { confermaOperazione } from './conferma.js';
import { el, pulsante } from './dom.js';
import { leggiOrari, modificaOrari, moduloOrari, riepilogoOrari } from './orari-offerta.js';
import { mostraEsito, mostraErroriForm, pulisciErroriForm } from './esiti-form.js';
import { LetturaRecente } from './lettura-recente.js';
import { descrizioneModalita, risolviEtichettaMisura, risolviMisureSconosciute } from './offerte-comune.js';

/**
 * Offerta della OPT: le misure dichiarate con la loro modalità di erogazione e il modulo per dichiararne altre.
 * Una lettura più recente dell'offerta rende inutili quelle precedenti.
 */
class OffertaOpt {
    constructor(optId, dom) {
        Object.assign(this, { optId, dom });
        const { form } = dom;
        this.fieldset = form.querySelector('fieldset.campi-form');
        this.sceltaMisure = form.querySelector('#offerta-misure');
        this.conteggioScelte = form.querySelector('#offerta-selezionate');
        this.orari = form.querySelector('#offerta-orari');
        this.selectMod = form.elements.tramiteProfessionista;
        this.submitBtn = form.querySelector('button[type="submit"]');
        this.esitoForm = form.querySelector('.picus-esito');
        this.misureAttive = [];
        this.mappaMisure = new Map();
        this.mappaOfferte = new Map();
        this.letture = new LetturaRecente();
        this.invioInCorso = false;
    }

    /** Caselle delle misure che si possono ancora aggiungere: quelle già nell'offerta sono spente. */
    caselleLibere() {
        return [...(this.sceltaMisure?.querySelectorAll('input[type="checkbox"]') ?? [])].filter(casella => !casella.disabled);
    }

    /** Misure spuntate e non ancora nell'offerta, nell'ordine del catalogo. */
    misureScelte() {
        return this.caselleLibere().filter(casella => casella.checked).map(casella => casella.value);
    }

    /**
     * Mentre il salvataggio è in corso caselle, modalità e pulsante restano fermi, così si salva esattamente ciò
     * che si vede; una rilettura dell'offerta nel frattempo non li riattiva.
     */
    bloccaModulo(bloccato) {
        if (this.fieldset) this.fieldset.disabled = bloccato;
        this.dom.form.setAttribute('aria-busy', String(bloccato));
    }

    /**
     * Mantiene nel DOM i campi ancora in uso: staccarli anche solo per reinserirli interrompe la digitazione.
     * @param {string[]} scelte identificativi delle misure selezionate, in ordine di catalogo
     */
    aggiornaGruppiOrari(scelte) {
        const rimasti = new Map([...this.orari.children].map(gruppo => [gruppo.dataset.misuraId, gruppo]));
        const ordinati = scelte.map(id => {
            const esistente = rimasti.get(id);
            if (esistente) {
                rimasti.delete(id);
                return esistente;
            }
            const titolo = risolviEtichettaMisura(id, this.mappaMisure).titolo;
            const gruppo = moduloOrari(titolo);
            gruppo.dataset.misuraId = id;
            return gruppo;
        });
        for (const escluso of rimasti.values()) escluso.remove();
        if (ordinati.some((gruppo, i) => gruppo !== this.orari.children[i])) {
            this.orari.replaceChildren(...ordinati);
        }
    }

    /** Il pulsante dice quante misure salva; senza misure scelte resta spento. */
    aggiornaScelte() {
        const scelte = this.misureScelte();
        this.aggiornaGruppiOrari(scelte);
        const quante = scelte.length;
        if (this.conteggioScelte) {
            this.conteggioScelte.textContent = quante === 0 ? 'Nessuna misura selezionata'
                : (quante === 1 ? '1 misura selezionata' : `${quante} misure selezionate`);
        }
        if (this.submitBtn) {
            this.submitBtn.disabled = quante === 0 || this.invioInCorso;
            this.submitBtn.textContent = quante > 1 ? `Salva ${quante} misure nell’offerta` : 'Salva nell’offerta';
        }
    }

    /**
     * Le misure attive del catalogo come caselle da spuntare: si scelgono con un clic, senza tasti. Quelle già
     * nell'offerta restano in vista, grigie e non selezionabili.
     */
    popolaSceltaMisure() {
        const { sceltaMisure } = this;
        if (!sceltaMisure) return;
        const precedenti = new Set(this.misureScelte());
        const attiveOrdinate = [...this.misureAttive].sort((a, b) =>
            String(a.dati.codice).localeCompare(String(b.dati.codice), 'it', { sensitivity: 'base' })
            || a.id - b.id
        );
        if (attiveOrdinate.length === 0) {
            sceltaMisure.replaceChildren(el('p', 'Nessuna misura attiva disponibile in catalogo.', 'scelte-vuoto'));
            this.aggiornaScelte();
            return;
        }
        sceltaMisure.replaceChildren(...attiveOrdinate.map(m => {
            const id = String(m.id);
            const dichiarata = this.mappaOfferte.has(id);
            const voce = el('label', null, dichiarata ? 'scelta scelta-dichiarata' : 'scelta');
            const casella = document.createElement('input');
            casella.type = 'checkbox';
            casella.name = 'misuraId';
            casella.value = id;
            casella.checked = dichiarata || precedenti.has(id);
            casella.disabled = dichiarata;
            const testo = el('span', null, 'scelta-testo');
            testo.append(el('strong', `${m.dati.codice} · ${m.dati.nome}`));
            if (dichiarata) testo.append(el('span', 'Già nell’offerta'));
            voce.append(casella, testo);
            return voce;
        }));
        this.aggiornaScelte();
    }

    /** Rilegge anche le modifiche di altre schede e sostituisce solo il dato scelto dall’utente. */
    async aggiornaMisura(id, modifica, messaggio) {
        const offerte = await api('/api/catalogo/offerte-opt/' + encodeURIComponent(this.optId), { condividi: false });
        const corrente = offerte.find(voce => String(voce.misuraId) === id);
        if (!corrente || !this.mappaOfferte.has(id)) {
            const avviso = 'Misura ritirata. Nessuna modifica salvata.';
            await this.carica({ preservaMessaggio: avviso });
            throw new Error(avviso);
        }
        const { tramiteProfessionista, fasce } = { ...corrente, ...modifica };
        await api('/api/catalogo/offerte-opt/misure/' + encodeURIComponent(id), {
            method: 'PUT', body: { tramiteProfessionista, fasce }
        });
        await this.carica({ preservaMessaggio: messaggio });
    }

    /** Diretta o tramite professionista: si preme la modalità non in vigore per cambiarla. */
    sceltaModalita(modalita, { id, info, offerta, riga }) {
        const prossimoValore = !offerta.tramiteProfessionista;
        const btnDiretta = el('button', 'Diretta', 'modalita-voce');
        const btnEsterna = el('button', 'Professionista esterno', 'modalita-voce');
        for (const [btn, attiva] of [[btnDiretta, !offerta.tramiteProfessionista], [btnEsterna, offerta.tramiteProfessionista]]) {
            btn.type = 'button';
            btn.setAttribute('aria-pressed', String(Boolean(attiva)));
        }
        const btnCambia = prossimoValore ? btnEsterna : btnDiretta;
        modalita.append(btnDiretta, btnEsterna);
        btnCambia.addEventListener('click', async () => {
            if (riga.occupata) return;
            if (!offerta.fasce?.length) {
                mostraEsito(riga.esito, 'Completa gli orari prima di cambiare la modalità.', { errore: true });
                return;
            }
            riga.occupa(true);
            mostraEsito(riga.esito, `Aggiornamento di ${info.titolo}…`);
            try {
                const msg = `${info.titolo}: ${descrizioneModalita(prossimoValore)}.`;
                await this.aggiornaMisura(id, { tramiteProfessionista: prossimoValore }, msg);
            } catch (causa) {
                mostraEsito(riga.esito, causa?.campi?.misuraId || causa?.message || 'Aggiornamento non riuscito.', {
                    errore: true,
                    mostraLogin: causa?.stato === 401
                });
                riga.occupa(false);
            }
        });
    }

    pulsanteRitira({ id, info, riga }) {
        const btnRitira = el('button', 'Ritira', 'btn btn-ghost btn-ghost-danger btn-sm');
        btnRitira.type = 'button';
        btnRitira.addEventListener('click', async () => {
            if (riga.occupata) return;
            riga.occupa(true);
            const confermata = await confermaOperazione({
                titolo: `Ritirare «${info.titolo}» dall’offerta?`,
                testo: 'Non comparirà più nelle nuove ricerche. Lo storico delle pratiche resta.',
                azione: 'Ritira',
                pericolo: true
            });
            if (!confermata) {
                riga.occupa(false);
                btnRitira.focus();
                return;
            }
            mostraEsito(riga.esito, `Ritiro di ${info.titolo} in corso…`);
            try {
                await api(`/api/catalogo/offerte-opt/misure/${encodeURIComponent(id)}`, { method: 'DELETE' });
                const msg = `${info.titolo} ritirata dall’offerta.`;
                mostraEsito(this.dom.esitoLista, msg);
                await this.carica({ preservaMessaggio: msg });
            } catch (causa) {
                mostraEsito(riga.esito, causa?.message || 'Impossibile ritirare la misura.', {
                    errore: true,
                    mostraLogin: causa?.stato === 401
                });
                riga.occupa(false);
            }
        });
        return btnRitira;
    }

    ripristinaFocusOrari(id) {
        const riga = [...this.dom.lista.querySelectorAll('article.record')].find(n => n.dataset.misuraId === id);
        const pulsanteOrari = riga?.querySelector('.modifica-orari') ?? document.getElementById('offerta-tab-attuale');
        pulsanteOrari?.focus({ preventScroll: true });
    }

    rigaOfferta(offerta) {
        const id = String(offerta.misuraId);
        const info = risolviEtichettaMisura(id, this.mappaMisure);
        const nodo = el('article', null, 'record');
        nodo.dataset.misuraId = id;
        const heading = el('div', null, 'record-heading');
        const identita = el('div');
        identita.className = 'misura-identita';
        const stato = el('span', info.attiva ? 'Attiva' : 'Disattivata', 'status-label');
        stato.dataset.attiva = String(Boolean(info.attiva));
        const descModalita = descrizioneModalita(offerta.tramiteProfessionista);
        identita.append(el('strong', info.nome), stato);
        const modalita = el('div', null, 'modalita-scelta');
        modalita.setAttribute('role', 'group');
        modalita.setAttribute('aria-label', `Erogazione di ${info.titolo}`);
        const azioni = el('div', null, 'picus-actions');
        const esitoRiga = el('p', '', 'picus-esito');
        esitoRiga.setAttribute('role', 'status');
        // Durante un'operazione sulla riga i suoi pulsanti restano disattivati.
        const riga = {
            esito: esitoRiga,
            occupata: false,
            occupa(disabled) {
                this.occupata = disabled;
                for (const b of heading.querySelectorAll('button')) b.disabled = disabled;
            }
        };
        if (info.attiva) {
            this.sceltaModalita(modalita, { id, info, offerta, riga });
            const testo = offerta.fasce?.length ? 'Modifica orari' : 'Completa orari';
            const modifica = pulsante(testo, () => modificaOrari(info.titolo, offerta.fasce,
                fasce => this.aggiornaMisura(id, { fasce }, 'Orari aggiornati per ' + info.titolo + '.'),
                () => this.ripristinaFocusOrari(id)));
            modifica.classList.add('modifica-orari');
            azioni.append(modifica);
        } else {
            modalita.append(el('span', descModalita));
        }
        azioni.append(this.pulsanteRitira({ id, info, riga }));
        heading.classList.add('offerta-riga');
        heading.append(el('span', info.codice, 'misura-codice'), identita, modalita, azioni);
        nodo.append(heading, riepilogoOrari(offerta.fasce), esitoRiga);
        return listRow(nodo, {
            text: `${info.titolo} ${descModalita} ${info.attiva ? 'Attiva' : 'Disattivata'}`,
            filters: { modalita: offerta.tramiteProfessionista ? 'PROFESSIONISTA' : 'DIRETTA' },
            data: offerta
        });
    }

    mostraOfferte() {
        const righe = [...this.mappaOfferte.values()]
            .sort((a, b) => a.misuraId - b.misuraId)
            .map(offerta => this.rigaOfferta(offerta));
        renderList(this.dom.lista, righe, {
            searchLabel: 'Cerca misura dichiarata',
            placeholder: 'Codice o denominazione',
            countLabels: ['misura dichiarata', 'misure dichiarate'],
            filters: [{
                key: 'modalita',
                label: 'Erogazione',
                labels: {
                    DIRETTA: 'Diretta',
                    PROFESSIONISTA: 'Tramite professionista'
                }
            }],
            empty: 'Nessuna misura dichiarata nell’offerta corrente. Usa «Dichiara misure» per aggiungere una misura attiva.'
        });
    }

    /**
     * Legge le misure attive e l'offerta. Una rilettura automatica (#441), dopo che il Banco ha cambiato il catalogo
     * o l'offerta è cambiata in un'altra scheda, chiede di nuovo anche le misure, lascia com'è l'esito mostrato e,
     * se non riesce, anche l'offerta già letta; con {@code rilancia} l'errore torna agli aggiornamenti.
     */
    async carica({ preservaMessaggio = '', automatica = false, rilancia = false } = {}) {
        const lettura = this.letture.avvia();
        const { lista, esitoLista } = this.dom;
        const rilettura = automatica && this.letta;
        lista.setAttribute('aria-busy', 'true');
        if (!preservaMessaggio && !rilettura) mostraEsito(esitoLista, 'Caricamento dell’offerta in corso…');
        try {
            const [attiveRes, offertaRes] = await Promise.all([
                rilettura ? this.misureDalServer(lettura.signal) : leggiElenco('/api/catalogo/misure'),
                api(`/api/catalogo/offerte-opt/${encodeURIComponent(this.optId)}`, { signal: lettura.signal, automatica })
            ]);
            if (!lettura.attuale()) return;
            this.misureAttive = Array.isArray(attiveRes) ? attiveRes : [];
            this.mappaMisure.clear();
            for (const m of this.misureAttive) this.mappaMisure.set(String(m.id), m);
            const offerte = Array.isArray(offertaRes) ? offertaRes : [];
            await risolviMisureSconosciute(offerte, this.mappaMisure);
            if (!lettura.attuale()) return;
            this.mappaOfferte.clear();
            for (const voce of offerte) this.mappaOfferte.set(String(voce.misuraId), voce);
            this.mostraOfferte();
            this.popolaSceltaMisure();
            if (this.fieldset) this.fieldset.disabled = this.invioInCorso;
            if (!rilettura) mostraEsito(esitoLista, preservaMessaggio);
            this.letta = true;
        } catch (causa) {
            if (!lettura.attuale()) return;
            if (!rilettura) {
                mostraEsito(esitoLista, causa?.message || 'Impossibile caricare l’offerta corrente.', {
                    errore: true,
                    mostraLogin: causa?.stato === 401
                });
            }
            if (rilancia) throw causa;
        } finally {
            if (lettura.attuale()) lista.setAttribute('aria-busy', 'false');
        }
    }

    /** Le misure attive appena lette valgono anche per gli altri pannelli che le mostrano. */
    async misureDalServer(signal) {
        const attive = await api('/api/catalogo/misure', { signal, automatica: true });
        if (Array.isArray(attive)) ricordaElenco('/api/catalogo/misure', attive);
        return attive;
    }

    async dichiara() {
        const { form } = this.dom;
        const { selectMod, submitBtn, esitoForm } = this;
        if (this.invioInCorso) return;
        pulisciErroriForm(form);
        mostraEsito(esitoForm, '');
        const scelte = this.misureScelte();
        if (scelte.length === 0) {
            mostraErroriForm(form, { misuraId: 'Seleziona almeno una misura da aggiungere.' });
            return;
        }
        const fascePerMisura = {};
        for (const gruppo of this.orari.children) {
            const fasce = leggiOrari(gruppo);
            if (!fasce) {
                mostraEsito(esitoForm, 'Completa gli orari di ' + gruppo.querySelector('legend').textContent + '.',
                    { errore: true });
                return;
            }
            fascePerMisura[gruppo.dataset.misuraId] = fasce;
        }
        const tramiteProfessionista = selectMod?.value === 'true';
        const inviate = new Set(scelte);
        this.invioInCorso = true;
        this.bloccaModulo(true);
        if (submitBtn) submitBtn.disabled = true;
        mostraEsito(esitoForm, scelte.length === 1 ? 'Salvataggio della misura in corso…' : `Salvataggio di ${scelte.length} misure in corso…`);
        try {
            await api('/api/catalogo/offerte-opt/misure', {
                method: 'PUT',
                body: { misure: scelte.map(Number), tramiteProfessionista, fascePerMisura }
            });
            const conferma = scelte.length === 1
                ? `${risolviEtichettaMisura(scelte[0], this.mappaMisure).titolo} aggiunta all’offerta (${descrizioneModalita(tramiteProfessionista)}).`
                : `${scelte.length} misure aggiunte all’offerta (${descrizioneModalita(tramiteProfessionista)}).`;
            mostraEsito(esitoForm, conferma);
            // Si tolgono soltanto le spunte salvate: dopo la rilettura quelle misure sono già nell'offerta.
            for (const casella of this.caselleLibere().filter(c => inviate.has(c.value))) casella.checked = false;
            await this.carica({ preservaMessaggio: conferma });
        } catch (causa) {
            mostraEsito(esitoForm, causa?.message || 'Impossibile salvare l’offerta.', {
                errore: true,
                mostraLogin: causa?.stato === 401
            });
            mostraErroriForm(form, causa?.campi);
            if (causa instanceof ErroreHttp && causa.stato === 400 && causa.campi?.misuraId) {
                // Una misura scelta è stata disattivata nel frattempo: si rilegge anche il catalogo, così sparisce.
                const attive = await api('/api/catalogo/misure').catch(() => null);
                if (Array.isArray(attive)) ricordaElenco('/api/catalogo/misure', attive);
                await this.carica({ preservaMessaggio: '' });
            }
        } finally {
            this.invioInCorso = false;
            this.bloccaModulo(false);
            this.aggiornaScelte();
        }
    }

    /**
     * Collega il modulo e segue il catalogo: la prima lettura parte quando il server segue già la pagina, le altre
     * quando il Banco cambia le misure o l'offerta cambia in un'altra scheda.
     */
    collega(segui) {
        const { form } = this.dom;
        this.sceltaMisure?.addEventListener('change', () => {
            pulisciErroriForm(form);
            mostraEsito(this.esitoForm, '');
            this.aggiornaScelte();
        });
        form.addEventListener('submit', event => {
            event.preventDefault();
            return this.dichiara();
        });
        let prima;
        const fatta = new Promise(risolvi => { prima = risolvi; });
        segui('catalogo', ({ automatica, rilancia } = {}) => this.carica({ automatica, rilancia }), {
            primaLettura: async ({ rilancia } = {}) => {
                try {
                    return await this.carica({ rilancia });
                } finally {
                    prima();
                }
            }
        });
        return fatta;
    }
}

/**
 * @param {{segui?: typeof iscrivi}} [dipendenze] iscrizione agli aggiornamenti, sostituibile nei test
 * @returns {Promise<void> | undefined} la prima lettura dell'offerta, se la sezione c'è
 */
export function initOfferteLatoOpt({ segui = iscrivi } = {}) {
    const optId = document.body?.dataset?.utente;
    const dom = {
        lista: document.getElementById('offerta-opt'),
        esitoLista: document.getElementById('offerta-opt-esito'),
        form: document.getElementById('dichiara-offerta')
    };
    const { lista, form } = dom;
    if (!lista || !form || !optId) return undefined;
    // Il modulo si collega una volta sola, anche se la pagina chiama l'avvio più volte.
    if (form.dataset?.offertaOptAttiva === 'true') return undefined;
    if (form.dataset) form.dataset.offertaOptAttiva = 'true';
    return new OffertaOpt(optId, dom).collega(segui);
}
