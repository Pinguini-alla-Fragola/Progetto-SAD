/** Offerte OPT lato organizzazione partner: dichiarazione delle misure offerte e loro modalità (#167). */
import { api, ErroreHttp } from './area-client.js';
import { leggiElenco } from './catalogo-condiviso.js';
import { renderList, listRow } from './list-view.js';
import { confermaOperazione } from './conferma.js';
import { el } from './dom.js';
import { mostraEsito, mostraErroriForm, pulisciErroriForm } from './esiti-form.js';
import { descrizioneModalita, risolviEtichettaMisura, risolviMisureSconosciute } from './offerte-comune.js';

/**
 * Offerta della OPT: le misure dichiarate con la loro modalità di erogazione, il calendario delle disponibilità e
 * il modulo per dichiararne altre. Una lettura più recente dell'offerta rende inutili quelle precedenti.
 */
class OffertaOpt {
    constructor(optId, dom) {
        Object.assign(this, { optId, dom });
        const { form } = dom;
        this.fieldset = form.querySelector('fieldset.campi-form');
        this.selectMisura = form.elements.misuraId;
        this.selectMod = form.elements.tramiteProfessionista;
        this.submitBtn = form.querySelector('button[type="submit"]');
        this.esitoForm = form.querySelector('.picus-esito');
        this.misureAttive = [];
        this.mappaMisure = new Map();
        this.mappaOfferte = new Map();
        this.progressivo = 0;
        this.invioInCorso = false;
        this.misuraDisponibilita = null;
    }

    mostraDisponibilita(id, titolo) {
        const { titoloDisponibilita, contenutoDisponibilita, modelloCalendario, vistaElenco, vistaDisponibilita } = this.dom;
        this.misuraDisponibilita = id;
        titoloDisponibilita.textContent = `Disponibilità · ${titolo}`;
        contenutoDisponibilita.replaceChildren(modelloCalendario.content.cloneNode(true));
        vistaElenco.hidden = true;
        vistaDisponibilita.hidden = false;
        titoloDisponibilita.focus();
    }

    tornaAllElenco(ripristinaFocus = this.dom.vistaDisponibilita.contains(document.activeElement)) {
        const { lista, vistaDisponibilita, vistaElenco, contenutoDisponibilita } = this.dom;
        const pulsante = [...lista.querySelectorAll('button[data-disponibilita-offerta]')]
            .find(btn => btn.dataset.disponibilitaOfferta === this.misuraDisponibilita && !btn.closest('.record').hidden);
        this.misuraDisponibilita = null;
        vistaDisponibilita.hidden = true;
        vistaElenco.hidden = false;
        contenutoDisponibilita.replaceChildren();
        if (ripristinaFocus) (pulsante ?? document.getElementById('offerta-opt-titolo'))?.focus();
    }

    /** Scegliendo una misura già dichiarata, il modulo propone la modalità in vigore. */
    sincronizzaModalitaForm() {
        const { selectMisura, selectMod } = this;
        if (!selectMisura || !selectMod) return;
        const corrente = this.mappaOfferte.get(String(selectMisura.value));
        if (corrente) {
            selectMod.value = String(Boolean(corrente.tramiteProfessionista));
            selectMod.dispatchEvent?.(new Event('scelte:aggiorna'));
        }
    }

    popolaSelectMisure() {
        const { selectMisura, submitBtn } = this;
        if (!selectMisura) return;
        const precedente = String(selectMisura.value || '');
        const attiveOrdinate = [...this.misureAttive].sort((a, b) =>
            String(a.dati.codice).localeCompare(String(b.dati.codice), 'it', { sensitivity: 'base' })
            || a.id - b.id
        );
        if (attiveOrdinate.length === 0) {
            selectMisura.replaceChildren(new Option('Nessuna misura attiva disponibile in catalogo', ''));
            selectMisura.disabled = true;
            if (submitBtn) submitBtn.disabled = true;
            return;
        }
        selectMisura.replaceChildren(...attiveOrdinate.map(m => {
            const giaDichiarata = this.mappaOfferte.has(String(m.id));
            return new Option(`${m.dati.codice} · ${m.dati.nome}` + (giaDichiarata ? ' (già dichiarata)' : ''), String(m.id));
        }));
        selectMisura.disabled = false;
        if (precedente && attiveOrdinate.some(m => String(m.id) === precedente)) selectMisura.value = precedente;
        if (submitBtn) submitBtn.disabled = false;
        this.sincronizzaModalitaForm();
    }

    pulsanteDisponibilita(id, info) {
        const disponibilita = el('button', 'Disponibilità', 'btn btn-secondary btn-sm');
        disponibilita.type = 'button';
        disponibilita.dataset.disponibilitaOfferta = id;
        disponibilita.setAttribute('aria-label', `Disponibilità per ${info.titolo}`);
        disponibilita.setAttribute('aria-controls', this.dom.vistaDisponibilita.id);
        disponibilita.addEventListener('click', () => this.mostraDisponibilita(id, info.titolo));
        return disponibilita;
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
            riga.occupa(true);
            mostraEsito(riga.esito, `Aggiornamento di ${info.titolo}…`);
            try {
                await api(`/api/catalogo/offerte-opt/misure/${encodeURIComponent(id)}`, {
                    method: 'PUT',
                    body: { tramiteProfessionista: prossimoValore }
                });
                const msg = `${info.titolo}: ${descrizioneModalita(prossimoValore)}.`;
                mostraEsito(this.dom.esitoLista, msg);
                await this.carica({ preservaMessaggio: msg });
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
                titolo: 'Ritirare questa misura dall’offerta?',
                richiesta: info.titolo,
                testo: 'La misura non risulterà più nell’offerta corrente per le nuove ricerche, conservando lo storico delle pratiche.',
                azione: 'Ritira misura',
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
            if (this.dom.modelloCalendario?.content && this.dom.vistaDisponibilita) azioni.append(this.pulsanteDisponibilita(id, info));
            this.sceltaModalita(modalita, { id, info, offerta, riga });
        } else {
            modalita.append(el('span', descModalita));
        }
        azioni.append(this.pulsanteRitira({ id, info, riga }));
        heading.classList.add('offerta-riga');
        heading.append(el('span', info.codice, 'misura-codice'), identita, modalita, azioni);
        nodo.append(heading, esitoRiga);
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
        if (this.misuraDisponibilita) {
            const info = risolviEtichettaMisura(this.misuraDisponibilita, this.mappaMisure);
            if (this.mappaOfferte.has(this.misuraDisponibilita) && info.attiva) {
                this.dom.titoloDisponibilita.textContent = `Disponibilità · ${info.titolo}`;
            } else {
                this.tornaAllElenco();
            }
        }
    }

    async carica({ preservaMessaggio = '' } = {}) {
        const richiesta = ++this.progressivo;
        const { lista, esitoLista, btnAggiorna } = this.dom;
        if (btnAggiorna) btnAggiorna.disabled = true;
        lista.setAttribute('aria-busy', 'true');
        if (!preservaMessaggio) mostraEsito(esitoLista, 'Caricamento dell’offerta in corso…');
        try {
            const [attiveRes, offertaRes] = await Promise.all([
                leggiElenco('/api/catalogo/misure'),
                api(`/api/catalogo/offerte-opt/${encodeURIComponent(this.optId)}`)
            ]);
            if (richiesta !== this.progressivo) return;
            this.misureAttive = Array.isArray(attiveRes) ? attiveRes : [];
            this.mappaMisure.clear();
            for (const m of this.misureAttive) this.mappaMisure.set(String(m.id), m);
            const offerte = Array.isArray(offertaRes) ? offertaRes : [];
            await risolviMisureSconosciute(offerte, this.mappaMisure);
            if (richiesta !== this.progressivo) return;
            this.mappaOfferte.clear();
            for (const voce of offerte) this.mappaOfferte.set(String(voce.misuraId), voce);
            this.mostraOfferte();
            this.popolaSelectMisure();
            if (this.fieldset) this.fieldset.disabled = false;
            mostraEsito(esitoLista, preservaMessaggio);
        } catch (causa) {
            if (richiesta !== this.progressivo) return;
            mostraEsito(esitoLista, causa?.message || 'Impossibile caricare l’offerta corrente.', {
                errore: true,
                mostraLogin: causa?.stato === 401
            });
        } finally {
            if (richiesta === this.progressivo) {
                lista.setAttribute('aria-busy', 'false');
                if (btnAggiorna) btnAggiorna.disabled = false;
            }
        }
    }

    async dichiara() {
        const { form } = this.dom;
        const { selectMisura, selectMod, submitBtn, esitoForm } = this;
        if (this.invioInCorso) return;
        pulisciErroriForm(form);
        mostraEsito(esitoForm, '');
        const misuraVal = String(selectMisura?.value || '').trim();
        if (!misuraVal) {
            mostraErroriForm(form, { misuraId: 'Seleziona una misura attiva da dichiarare.' });
            return;
        }
        const tramiteProfessionista = selectMod?.value === 'true';
        const info = risolviEtichettaMisura(misuraVal, this.mappaMisure);
        this.invioInCorso = true;
        if (submitBtn) submitBtn.disabled = true;
        mostraEsito(esitoForm, `Salvataggio di ${info.titolo} in corso…`);
        try {
            await api(`/api/catalogo/offerte-opt/misure/${encodeURIComponent(misuraVal)}`, {
                method: 'PUT',
                body: { tramiteProfessionista }
            });
            const conferma = `Offerta salvata per ${info.titolo} (${descrizioneModalita(tramiteProfessionista)}).`;
            mostraEsito(esitoForm, conferma);
            await this.carica({ preservaMessaggio: conferma });
        } catch (causa) {
            mostraEsito(esitoForm, causa?.message || 'Impossibile salvare l’offerta.', {
                errore: true,
                mostraLogin: causa?.stato === 401
            });
            mostraErroriForm(form, causa?.campi);
            if (causa instanceof ErroreHttp && causa.stato === 400 && causa.campi?.misuraId) {
                await this.carica({ preservaMessaggio: '' });
            }
        } finally {
            this.invioInCorso = false;
            if (submitBtn && selectMisura && !selectMisura.disabled) submitBtn.disabled = false;
        }
    }

    collega() {
        const { form, btnAggiorna, contenutoDisponibilita } = this.dom;
        document.getElementById('offerta-opt-indietro')?.addEventListener('click', () => this.tornaAllElenco(true));
        contenutoDisponibilita?.addEventListener('submit', event => event.preventDefault());
        this.selectMisura?.addEventListener('change', () => {
            pulisciErroriForm(form);
            mostraEsito(this.esitoForm, '');
            this.sincronizzaModalitaForm();
        });
        btnAggiorna?.addEventListener('click', () => this.carica());
        document.querySelector('.area-nav a[href="#offerta"]')?.addEventListener('click', () => this.carica());
        document.getElementById('offerta-tab-attuale')?.addEventListener('click', () => this.carica());
        form.addEventListener('submit', event => {
            event.preventDefault();
            return this.dichiara();
        });
        return this.carica();
    }
}

export function initOfferteLatoOpt() {
    const optId = document.body?.dataset?.utente;
    const dom = {
        lista: document.getElementById('offerta-opt'),
        esitoLista: document.getElementById('offerta-opt-esito'),
        btnAggiorna: document.getElementById('offerta-opt-aggiorna'),
        form: document.getElementById('dichiara-offerta'),
        modelloCalendario: document.getElementById('anteprima-calendario-offerta'),
        vistaElenco: document.getElementById('offerta-opt-elenco'),
        vistaDisponibilita: document.getElementById('offerta-opt-disponibilita'),
        titoloDisponibilita: document.getElementById('offerta-opt-disponibilita-titolo'),
        contenutoDisponibilita: document.getElementById('offerta-opt-disponibilita-contenuto')
    };
    const { lista, form } = dom;
    if (!lista || !form || !optId) return undefined;
    // Il modulo si collega una volta sola, anche se la pagina chiama l'avvio più volte.
    if (form.dataset?.offertaOptAttiva === 'true') return undefined;
    if (form.dataset) form.dataset.offertaOptAttiva = 'true';
    return new OffertaOpt(optId, dom).collega();
}
