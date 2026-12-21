/** Offerte OPT lato organizzazione partner: dichiarazione delle misure offerte, loro modalità e orari (#167, #655). */
import { iscrivi } from './aggiornamenti.js';
import { api, ErroreHttp } from './area-client.js';
import { leggiElenco, ricordaElenco } from './catalogo-condiviso.js';
import { renderList, listRow } from './list-view.js';
import { confermaOperazione } from './conferma.js';
import { el, pulsante } from './dom.js';
import { apriPannelloOrari, icona, riepilogoOrari } from './orari-offerta.js';
import { mostraAttesa, mostraEsito, mostraErroriForm, pulisciErroriForm } from './esiti-form.js';
import { mostraFatto } from './attesa-pulsante.js';
import { LetturaRecente } from './lettura-recente.js';
import { descrizioneModalita, risolviEtichettaMisura, risolviMisureSconosciute } from './offerte-comune.js';

/**
 * Contenuto del pulsante che apre gli orari: il riepilogo e «Modifica», oppure l'avviso che mancano. Il pulsante
 * resta lo stesso nodo, così una rilettura non gli toglie il fuoco.
 */
function riempiVoceOrari(voce, titolo, fasce, { conNome = false } = {}) {
    const presenti = Boolean(fasce?.length);
    voce.classList.toggle('voce-orari-mancanti', !presenti);
    voce.setAttribute('aria-label', (presenti ? 'Modifica gli orari di ' : 'Aggiungi gli orari di ') + titolo);
    const testo = el('span', null, 'voce-orari-testo');
    if (!presenti) testo.append(icona('clock'));
    if (conNome) {
        const nome = el('span', null, 'voce-orari-nome');
        nome.append(el('strong', titolo), riepilogoOrari(fasce));
        testo.append(nome);
    } else {
        testo.append(riepilogoOrari(fasce));
    }
    const azione = el('span', presenti ? 'Modifica' : 'Aggiungi', 'voce-orari-azione');
    azione.append(icona('chevron'));
    voce.replaceChildren(testo, azione);
}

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
        this.dopoScelta = [...form.querySelectorAll('[data-dopo-scelta]')];
        // Orari in preparazione per le misure da dichiarare: restano anche se la misura si toglie e si rimette.
        this.bozze = new Map();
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

    /** Altre misure da cui copiare gli orari: le bozze già pronte e le misure dell'offerta con orari. */
    sorgentiOrari(esclusa) {
        const sorgenti = [];
        for (const [id, fasce] of this.bozze) {
            if (id !== esclusa && fasce.length && this.misureScelte().includes(id)) {
                sorgenti.push({ titolo: risolviEtichettaMisura(id, this.mappaMisure).titolo + ' (da salvare)', fasce });
            }
        }
        for (const offerta of [...this.mappaOfferte.values()].sort((a, b) => a.misuraId - b.misuraId)) {
            const id = String(offerta.misuraId);
            if (id !== esclusa && offerta.fasce?.length) {
                sorgenti.push({ titolo: risolviEtichettaMisura(id, this.mappaMisure).titolo, fasce: offerta.fasce });
            }
        }
        return sorgenti;
    }

    /**
     * Mantiene nel DOM le voci ancora in uso: una rilettura non deve togliere il fuoco a quella appena usata.
     * @param {string[]} scelte identificativi delle misure selezionate, in ordine di catalogo
     */
    aggiornaVociOrari(scelte) {
        if (!this.orari) return;
        const rimaste = new Map([...this.orari.children].map(voce => [voce.dataset.misuraId, voce]));
        const ordinate = scelte.map(id => {
            const voce = rimaste.get(id) ?? this.nuovaVoceBozza(id);
            rimaste.delete(id);
            riempiVoceOrari(voce, risolviEtichettaMisura(id, this.mappaMisure).titolo, this.bozze.get(id), { conNome: true });
            return voce;
        });
        for (const esclusa of rimaste.values()) esclusa.remove();
        if (ordinate.some((voce, i) => voce !== this.orari.children[i])) this.orari.replaceChildren(...ordinate);
    }

    nuovaVoceBozza(id) {
        const voce = pulsante(null, () => {
            const info = risolviEtichettaMisura(id, this.mappaMisure);
            apriPannelloOrari({
                codice: info.codice, nome: info.nome,
                fasce: this.bozze.get(id) ?? [],
                sorgenti: this.sorgentiOrari(id),
                salva: fasce => {
                    this.bozze.set(id, fasce);
                    mostraEsito(this.esitoForm, '');
                    this.aggiornaScelte();
                },
                allaChiusura: () => voce.focus({ preventScroll: true })
            });
        }, 'voce-orari');
        voce.dataset.misuraId = id;
        return voce;
    }

    /** Misure scelte ancora senza orari. */
    senzaOrari(scelte = this.misureScelte()) {
        return scelte.filter(id => !this.bozze.get(id)?.length);
    }

    /** Il pulsante dice quante misure salva; senza misure scelte resta spento. */
    aggiornaScelte() {
        const scelte = this.misureScelte();
        this.aggiornaVociOrari(scelte);
        const quante = scelte.length;
        // Chi eroga e gli orari servono solo mentre si sceglie: senza misure spuntate restano nascosti.
        for (const sezione of this.dopoScelta) sezione.hidden = quante === 0;
        const mancanti = this.senzaOrari(scelte).length;
        if (this.conteggioScelte) {
            const selezionate = quante === 0 ? 'Nessuna misura selezionata'
                : (quante === 1 ? '1 misura selezionata' : `${quante} misure selezionate`);
            this.conteggioScelte.textContent = !quante || !mancanti ? selezionate
                : `${selezionate} · ${mancanti === 1 ? '1 senza orari' : mancanti + ' senza orari'}`;
        }
        if (this.submitBtn) {
            this.submitBtn.disabled = quante === 0 || mancanti > 0 || this.invioInCorso;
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

    /**
     * Rilegge l'offerta quando la misura non c'è più o i suoi orari sono cambiati altrove, così la riga mostra i
     * dati veri; l'errore torna a chi ha chiesto la modifica. Dopo un 404 la rilettura ha già ridisegnato l'elenco:
     * l'errore lo dice con {@code fuoriElenco}, perché la riga di chi ha chiesto la modifica non è più nella pagina.
     */
    async dopoRifiuto(causa) {
        if (causa?.stato === 404) {
            await this.carica({ dopoAzione: true });
            throw Object.assign(new Error('Questa misura non è più nell’offerta: nessuna modifica salvata.'),
                { fuoriElenco: true });
        }
        if (causa?.stato === 409) await this.carica({ automatica: true });
        throw causa;
    }

    async cambiaModalita(id, tramiteProfessionista) {
        try {
            await api(`/api/catalogo/offerte-opt/misure/${encodeURIComponent(id)}/modalita`, {
                method: 'PUT', body: { tramiteProfessionista }
            });
        } catch (causa) {
            await this.dopoRifiuto(causa);
        }
        await this.carica({ dopoAzione: true });
    }

    /**
     * Apre il pannello degli orari di una misura già offerta. Si salva sulla versione letta: se intanto un'altra
     * scheda li ha cambiati, il pannello lo dice e un secondo «Salva orari» li sostituisce consapevolmente.
     */
    apriOrari({ id, info, offerta }) {
        let versione = offerta.versioneOrari ?? 0;
        apriPannelloOrari({
            codice: info.codice, nome: info.nome,
            fasce: offerta.fasce ?? [],
            sorgenti: this.sorgentiOrari(id),
            salva: async fasce => {
                try {
                    await api(`/api/catalogo/offerte-opt/misure/${encodeURIComponent(id)}/orari`, {
                        method: 'PUT', body: { versione, fasce }
                    });
                } catch (causa) {
                    if (causa?.stato === 409) {
                        await this.carica({ automatica: true });
                        versione = this.mappaOfferte.get(id)?.versioneOrari ?? versione;
                        throw new Error('Gli orari sono stati cambiati in un’altra scheda. '
                            + 'Premi di nuovo «Salva orari» per sostituirli con questi.');
                    }
                    await this.dopoRifiuto(causa);
                }
                await this.carica({ dopoAzione: true });
            },
            allaChiusura: () => this.ripristinaFocusOrari(id)
        });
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
            mostraAttesa(riga.esito, `Aggiornamento di ${info.titolo}`);
            try {
                // La riga mostra già la modalità scelta: nessun testo di conferma.
                await this.cambiaModalita(id, prossimoValore);
            } catch (causa) {
                const testo = causa?.campi?.misuraId || causa?.message || 'Modalità non cambiata. Riprova.';
                if (causa?.fuoriElenco) {
                    // Se la rilettura non è riuscita la vecchia riga è ancora in pagina: la sua attesa si chiude.
                    mostraEsito(riga.esito, '');
                    this.mostraErroreFuoriElenco(testo);
                } else {
                    mostraEsito(riga.esito, testo, { errore: true, mostraLogin: causa?.stato === 401 });
                }
                riga.occupa(false);
            }
        });
    }

    /** Menu «Altre azioni» della riga: tiene «Ritira» lontano dai comandi di tutti i giorni. */
    menuRiga(contesto) {
        const { info } = contesto;
        const radice = el('div', null, 'offerta-menu');
        const apri = el('button', null, 'btn-icona');
        apri.type = 'button';
        apri.setAttribute('aria-label', 'Altre azioni su ' + info.titolo);
        apri.setAttribute('aria-haspopup', 'menu');
        apri.setAttribute('aria-expanded', 'false');
        apri.append(icona('more'));
        const voci = el('div', null, 'offerta-menu-voci');
        voci.setAttribute('role', 'menu');
        voci.hidden = true;
        // L'ascolto dei clic sul documento dura quanto il menu aperto, comunque si chiuda.
        let ascolto = null;
        const chiudi = (riportaFuoco = false) => {
            ascolto?.abort();
            ascolto = null;
            voci.hidden = true;
            apri.setAttribute('aria-expanded', 'false');
            if (riportaFuoco) apri.focus();
        };
        apri.addEventListener('click', () => {
            if (!voci.hidden) return chiudi();
            voci.hidden = false;
            apri.setAttribute('aria-expanded', 'true');
            voci.querySelector('[role="menuitem"]')?.focus();
            // Un clic altrove chiude il menu.
            ascolto = new AbortController();
            document.addEventListener?.('pointerdown', evento => {
                if (!radice.contains(evento.target)) chiudi();
            }, { signal: ascolto.signal });
        });
        voci.addEventListener('keydown', evento => {
            if (evento.key === 'Escape') {
                evento.preventDefault();
                chiudi(true);
            } else if (evento.key === 'Tab') {
                chiudi();
            }
        });
        const ritira = this.pulsanteRitira(contesto, chiudi);
        voci.append(ritira);
        radice.append(apri, voci);
        return radice;
    }

    pulsanteRitira({ id, info, riga }, chiudiMenu = () => {}) {
        const btnRitira = el('button', null, 'rischio');
        btnRitira.type = 'button';
        btnRitira.setAttribute('role', 'menuitem');
        btnRitira.append(icona('close'), el('span', 'Ritira'));
        btnRitira.addEventListener('click', async () => {
            if (riga.occupata) return;
            chiudiMenu();
            riga.occupa(true);
            const confermata = await confermaOperazione({
                titolo: `Ritirare «${info.titolo}» dall’offerta?`,
                testo: 'Non comparirà più nelle nuove ricerche. Lo storico delle pratiche resta.',
                azione: 'Ritira',
                pericolo: true
            });
            if (!confermata) {
                riga.occupa(false);
                chiudiMenu(true);
                return;
            }
            mostraAttesa(riga.esito, `Ritiro di ${info.titolo}`);
            try {
                await api(`/api/catalogo/offerte-opt/misure/${encodeURIComponent(id)}`, { method: 'DELETE' });
                // La riga sparisce dall'offerta: nessun testo di conferma.
                await this.carica({ dopoAzione: true });
            } catch (causa) {
                mostraEsito(riga.esito, causa?.message || 'Misura non ritirata. Riprova.', {
                    errore: true,
                    mostraLogin: causa?.stato === 401
                });
                riga.occupa(false);
            }
        });
        return btnRitira;
    }

    /**
     * Errore di una riga che la rilettura ha tolto dall'elenco: va nell'esito dell'elenco, che resta nella pagina,
     * insieme all'errore della rilettura stessa se non è riuscita.
     */
    mostraErroreFuoriElenco(testo) {
        const lettura = this.erroreLettura;
        const motivo = lettura ? `${testo} ${lettura.message || 'Offerta non caricata. Riprova.'}` : testo;
        mostraEsito(this.dom.esitoLista, motivo, { errore: true, mostraLogin: lettura?.stato === 401 });
    }

    ripristinaFocusOrari(id) {
        const riga = [...this.dom.lista.querySelectorAll('article.record')].find(n => n.dataset.misuraId === id);
        const pulsanteOrari = riga?.querySelector('.voce-orari') ?? document.getElementById('offerta-tab-attuale');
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
        const esitoRiga = el('p', '', 'picus-esito');
        esitoRiga.setAttribute('role', 'status');
        // Durante un'operazione sulla riga i suoi pulsanti restano disattivati.
        const riga = {
            esito: esitoRiga,
            occupata: false,
            occupa(disabled) {
                this.occupata = disabled;
                for (const b of nodo.querySelectorAll('button')) b.disabled = disabled;
            }
        };
        let orari;
        if (info.attiva) {
            this.sceltaModalita(modalita, { id, info, offerta, riga });
            orari = pulsante(null, () => {
                if (!riga.occupata) this.apriOrari({ id, info, offerta });
            }, 'voce-orari');
            riempiVoceOrari(orari, info.titolo, offerta.fasce);
        } else {
            modalita.append(el('span', descModalita));
            orari = el('div', null, 'voce-orari voce-orari-ferma');
            orari.append(riepilogoOrari(offerta.fasce, { vuoto: 'Nessun orario indicato' }));
        }
        heading.classList.add('offerta-riga');
        heading.append(el('span', info.codice, 'misura-codice'), identita, modalita, this.menuRiga({ id, info, riga }));
        nodo.append(heading, orari, esitoRiga);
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
    async carica({ dopoAzione = false, automatica = false, rilancia = false } = {}) {
        const lettura = this.letture.avvia();
        const { lista, esitoLista } = this.dom;
        const rilettura = automatica && this.letta;
        lista.setAttribute('aria-busy', 'true');
        if (!dopoAzione && !rilettura) mostraAttesa(esitoLista, 'Caricamento dell’offerta');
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
            if (!rilettura) mostraEsito(esitoLista, '');
            this.letta = true;
            this.erroreLettura = null;
        } catch (causa) {
            if (!lettura.attuale()) return;
            this.erroreLettura = causa;
            if (!rilettura) {
                mostraEsito(esitoLista, causa?.message || 'Offerta non caricata. Riprova.', {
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
        const mancanti = this.senzaOrari(scelte);
        if (mancanti.length) {
            const nomi = mancanti.map(id => risolviEtichettaMisura(id, this.mappaMisure).codice).join(', ');
            mostraEsito(esitoForm, 'Inserisci gli orari di ' + nomi + '.', { errore: true });
            this.orari?.querySelector(`[data-misura-id="${mancanti[0]}"]`)?.focus();
            return;
        }
        const fascePerMisura = Object.fromEntries(scelte.map(id => [id, this.bozze.get(id)]));
        const tramiteProfessionista = selectMod?.value === 'true';
        const inviate = new Set(scelte);
        this.invioInCorso = true;
        this.bloccaModulo(true);
        if (submitBtn) submitBtn.disabled = true;
        mostraAttesa(esitoForm, 'Salvataggio');
        try {
            await api('/api/catalogo/offerte-opt/misure', {
                method: 'PUT',
                body: { misure: scelte.map(Number), tramiteProfessionista, fascePerMisura }
            });
            // Le misure aggiunte compaiono nell'offerta: basta la spunta sul pulsante.
            mostraEsito(esitoForm, '');
            if (submitBtn) mostraFatto(submitBtn, 'Salvato');
            // Si tolgono soltanto le spunte salvate: dopo la rilettura quelle misure sono già nell'offerta.
            for (const casella of this.caselleLibere().filter(c => inviate.has(c.value))) casella.checked = false;
            for (const id of inviate) this.bozze.delete(id);
            await this.carica({ dopoAzione: true });
        } catch (causa) {
            mostraEsito(esitoForm, causa?.message || 'Offerta non salvata. Riprova.', {
                errore: true,
                mostraLogin: causa?.stato === 401
            });
            mostraErroriForm(form, causa?.campi);
            if (causa instanceof ErroreHttp && causa.stato === 400 && causa.campi?.misuraId) {
                // Una misura scelta è stata disattivata nel frattempo: si rilegge anche il catalogo, così sparisce.
                const attive = await api('/api/catalogo/misure').catch(() => null);
                if (Array.isArray(attive)) ricordaElenco('/api/catalogo/misure', attive);
                await this.carica();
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
