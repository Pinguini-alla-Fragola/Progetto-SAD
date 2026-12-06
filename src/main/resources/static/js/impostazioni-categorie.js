import { api, CODICE_IMPOSTAZIONI_BLOCCATE } from './area-client.js';
import { confermaOperazione } from './conferma.js';
import { el } from './dom.js';
import { renderList } from './list-view.js';
import { ultimoTrimestreConcluso } from './periodo-monitoraggio.js';

const byId = id => document.getElementById(id);
const NOMI_TRACCIATI = { 'TM-OPT-01': 'Conteggi OPT', 'TM-OP-01': 'Schede Operatori' };
const NUMERI_TRIMESTRE = [1, 2, 3, 4];
const indicePeriodo = ({ anno, numero }) => anno * 4 + numero;
const nomePeriodo = ({ anno, numero }) => numero + 'º trimestre ' + anno;
const MESI_TRIMESTRE = ['gennaio – marzo', 'aprile – giugno', 'luglio – settembre', 'ottobre – dicembre'];
const STATI_TRIMESTRE = {
    LEGACY: { testo: 'Storico', classe: 'storico' },
    PUBBLICATA: { testo: 'Pubblicato', classe: 'pubblicato' },
    NESSUNA: { testo: 'Da configurare', classe: 'da-configurare' }
};
const STATI_VERSIONE = { BOZZA: 'Bozza', PUBBLICATA: 'Pubblicata', LEGACY: 'Storica' };

function pulsante(testo, classe = 'btn btn-secondary btn-sm') {
    const nodo = el('button', testo, classe);
    nodo.type = 'button';
    return nodo;
}

function riepilogoDifferenze(precedente, nuova) {
    const vecchie = new Map((precedente?.voci ?? []).map(voce => [voce.codice, voce]));
    const nuove = new Map(nuova.voci.map(voce => [voce.codice, voce]));
    const aggiunte = nuova.voci.filter(voce => !vecchie.has(voce.codice));
    const rimosse = [...vecchie.values()].filter(voce => !nuove.has(voce.codice));
    const modificate = nuova.voci.filter(voce => {
        const prima = vecchie.get(voce.codice);
        return prima && (prima.descrizione !== voce.descrizione || prima.definizione !== voce.definizione);
    });
    const riepilogo = el('div', null, 'dettagli-pubblicazione');
    riepilogo.append(el('h3', 'Variazioni delle categorie'));
    if (precedente) riepilogo.append(el('p', 'Confronto con «' + precedente.descrizione + '».'));
    if (!aggiunte.length && !modificate.length && !rimosse.length) {
        riepilogo.append(el('p', 'Nessuna variazione.'));
    }
    for (const [titolo, voci] of [['Aggiunte', aggiunte], ['Modificate', modificate], ['Rimosse', rimosse]]) {
        if (voci.length === 0) continue;
        const lista = el('ul');
        for (const voce of voci) lista.append(el('li', voce.descrizione));
        riepilogo.append(el('h4', titolo), lista);
    }
    return riepilogo;
}

function riepilogoImpatto(assegnazioni, periodiConInvii, periodo) {
    const noti = new Map();
    for (const numero of NUMERI_TRIMESTRE) {
        const trimestre = { anno: periodo.anno, numero };
        noti.set(indicePeriodo(trimestre), trimestre);
    }
    for (const trimestre of periodiConInvii) noti.set(indicePeriodo(trimestre), trimestre);
    noti.delete(indicePeriodo(periodo));
    for (const { periodo: trimestre } of assegnazioni) noti.delete(indicePeriodo(trimestre));

    const sezione = el('div');
    sezione.append(el('h3', 'Effetto della prima pubblicazione'));
    sezione.append(el('p', 'Gli altri trimestri senza configurazione resteranno chiusi ai nuovi invii. '
        + 'L’elenco include i trimestri dell’anno selezionato e quelli con invii già registrati.'));
    const lista = el('ul');
    for (const [, trimestre] of [...noti].sort(([a], [b]) => a - b)) {
        const rendicontato = periodiConInvii.some(p => indicePeriodo(p) === indicePeriodo(trimestre));
        lista.append(el('li', nomePeriodo(trimestre) + (rendicontato ? ' · con invii registrati' : '')));
    }
    if (noti.size) sezione.append(lista);
    else sezione.append(el('p', 'Tutti i periodi mostrati hanno già una configurazione.'));
    return sezione;
}

function campoCategoria(titolo, nome, valore, obbligatorio = true) {
    const label = el('label', null, 'campo');
    const definizione = nome === 'voceDefinizione';
    const input = el(definizione ? 'textarea' : 'input', null, 'form-control');
    if (definizione) input.rows = 2;
    else input.type = 'text';
    input.name = nome;
    input.value = valore ?? '';
    input.required = obbligatorio;
    input.maxLength = definizione ? 1000 : nome === 'voceCodice' ? 64 : 255;
    label.append(el('span', titolo), input);
    return label;
}

/** Voci della versione in uso, nell'ordine stabilito. */
function elencoVoci(versione) {
    const lista = el('ol', null, 'categorie-in-uso');
    for (const voce of [...versione.voci].sort((a, b) => a.ordine - b.ordine)) {
        const riga = el('li');
        riga.append(el('strong', voce.descrizione));
        if (voce.definizione && voce.definizione !== voce.descrizione) riga.append(el('span', voce.definizione));
        lista.append(riga);
    }
    return lista;
}

/**
 * Categorie dei tracciati per trimestre: il Banco crea una bozza, la salva e la pubblica per un trimestre, oppure
 * riusa una versione già pubblicata. Una pubblicazione è definitiva.
 */
class CategorieTracciato {
    constructor() {
        this.dom = Object.fromEntries(Object.entries({
            tracciato: 'tracciato-configurazione-categorie', anno: 'anno-configurazione-categorie',
            tabella: 'categorie-trimestri', esito: 'categorie-esito', selezionato: 'categorie-periodo',
            titoloPeriodo: 'categorie-periodo-titolo', assegnata: 'categorie-versione-assegnata',
            azioni: 'categorie-azioni', riusa: 'riusa-categorie', modifica: 'modifica-categorie',
            formBozza: 'bozza-tm-opt', esitoBozza: 'bozza-tm-opt-esito', voci: 'voci-bozza-tm-opt',
            origineBozza: 'origine-bozza-tracciato', formPubblica: 'pubblica-tm-opt',
            esitoPubblica: 'pubblica-tm-opt-esito', archivio: 'categorie-archivio',
            listaVersioni: 'versioni-tm-opt-lista', riprova: 'aggiorna-versioni-tm-opt'
        }).map(([nome, id]) => [nome, byId(id)]));
        const iniziale = ultimoTrimestreConcluso();
        this.periodo = { anno: iniziale.anno, numero: iniziale.trimestre };
        this.tracciato = this.dom.tracciato.value;
        this.piano = null;
        this.versioni = [];
        this.bozza = null;
        this.bozzaModificata = false;
        this.inCorso = false;
        this.caricamentoTentato = false;
        this.dom.anno.value = this.periodo.anno;
    }

    percorso() {
        return '/api/monitoraggio/tracciati/' + encodeURIComponent(this.tracciato);
    }

    assegnazione(trimestre) {
        return this.piano.assegnazioni.find(a => indicePeriodo(a.periodo) === indicePeriodo(trimestre));
    }

    /** Versione da cui partire: quella dell'ultimo trimestre configurato prima di questo, o lo storico. */
    basePerPeriodo() {
        const precedenti = this.piano.assegnazioni
            .filter(a => indicePeriodo(a.periodo) < indicePeriodo(this.periodo))
            .sort((a, b) => indicePeriodo(b.periodo) - indicePeriodo(a.periodo));
        return this.versioni.find(v => v.id === precedenti[0]?.versioneId) ?? this.versioni.find(v => v.stato === 'LEGACY');
    }

    occupa(occupato) {
        const { tracciato, anno, riprova, formBozza, formPubblica } = this.dom;
        this.inCorso = occupato;
        tracciato.disabled = anno.disabled = riprova.disabled = occupato;
        for (const form of [formBozza, formPubblica]) {
            for (const controllo of form.querySelectorAll('input, textarea, select, button')) controllo.disabled = occupato;
        }
        if (!occupato) this.aggiornaRimozione();
    }

    async lasciaBozza() {
        if (this.dom.formBozza.hidden || !this.bozzaModificata) return true;
        return confermaOperazione({
            titolo: 'Abbandonare le modifiche alla bozza?',
            richiesta: nomePeriodo(this.periodo),
            testo: 'Le modifiche apportate dopo l’ultimo salvataggio andranno perse.',
            azione: 'Abbandona modifiche'
        });
    }

    aggiornaRimozione() {
        const { voci } = this.dom;
        for (const bottone of voci.querySelectorAll('.rimuovi-voce-bozza')) {
            bottone.disabled = this.inCorso || voci.childElementCount <= 1;
        }
    }

    aggiungiVoce(voce = {}) {
        const { voci } = this.dom;
        const riga = el('li', null, 'categoria-bozza');
        const testa = el('div', null, 'categoria-bozza-testa');
        const codice = el('details', null, 'categoria-codice');
        const campoCodice = campoCategoria('Codice categoria', 'voceCodice', voce.codice, false);
        campoCodice.querySelector('input').readOnly = true;
        codice.append(el('summary', 'Codice tecnico'), campoCodice);
        if (!voce.codice) codice.append(el('p', 'Il codice viene assegnato al salvataggio.', 'picus-meta'));
        const rimuovi = pulsante('Rimuovi', 'btn btn-ghost btn-sm rimuovi-voce-bozza');
        rimuovi.addEventListener('click', () => {
            if (this.inCorso || voci.childElementCount <= 1) return;
            riga.remove();
            this.bozzaModificata = true;
            this.aggiornaRimozione();
        });
        testa.append(el('span', null, 'categoria-bozza-numero'), rimuovi);
        const campi = el('div', null, 'categoria-bozza-campi');
        campi.append(campoCategoria('Nome', 'voceDescrizione', voce.descrizione),
            campoCategoria('Come si conta', 'voceDefinizione', voce.definizione));
        riga.append(testa, campi, codice);
        voci.append(riga);
        this.aggiornaRimozione();
        return riga;
    }

    apriEditor(versione, sorgente) {
        const { formPubblica, azioni, assegnata, formBozza, esitoBozza, origineBozza, voci } = this.dom;
        this.bozza = versione;
        this.bozzaModificata = false;
        formPubblica.hidden = true;
        azioni.hidden = assegnata.hidden = true;
        formBozza.hidden = false;
        esitoBozza.textContent = '';
        origineBozza.hidden = !sorgente?.voci.length;
        origineBozza.textContent = sorgente?.voci.length ? 'Categorie copiate da «' + sorgente.descrizione + '».' : '';
        formBozza.elements.descrizioneVersione.value = versione?.descrizione ?? 'Categorie ' + nomePeriodo(this.periodo);
        const elenco = [...(versione?.voci ?? sorgente?.voci ?? [])].sort((a, b) => a.ordine - b.ordine);
        voci.replaceChildren();
        for (const voce of elenco) this.aggiungiVoce(voce);
        if (!elenco.length) this.aggiungiVoce();
        queueMicrotask(() => formBozza.elements.descrizioneVersione.focus());
    }

    async apriBozza(versione) {
        if (this.inCorso || this.assegnazione(this.periodo) || !await this.lasciaBozza()) return;
        this.occupa(true);
        try {
            const aggiornata = await api(this.percorso() + '/versioni/' + encodeURIComponent(versione.id));
            if (aggiornata.stato !== 'BOZZA') {
                this.mostraPeriodo();
                this.dom.esito.textContent = 'La versione è già pubblicata.';
                return;
            }
            this.apriEditor(aggiornata);
        } catch (errore) {
            this.dom.esito.textContent = errore.message;
        } finally {
            this.occupa(false);
        }
    }

    mostraArchivio(configurabile) {
        const righe = this.versioni.map(versione => {
            const riga = el('article', null, 'account-row');
            const identita = el('div', null, 'account-identity');
            const dettagli = el('details');
            dettagli.append(el('summary', 'Codice versione'), el('span', versione.codiceVersione));
            identita.append(el('strong', versione.descrizione), dettagli);
            const azioniVersione = el('div', null, 'picus-actions');
            if (configurabile && versione.stato === 'BOZZA') {
                const apri = pulsante('Riprendi bozza');
                apri.addEventListener('click', () => this.apriBozza(versione));
                azioniVersione.append(apri);
            }
            riga.append(identita, el('span', STATI_VERSIONE[versione.stato]), azioniVersione);
            return riga;
        });
        renderList(this.dom.listaVersioni, righe, { columns: ['Versione', 'Stato', 'Azioni'], empty: 'Nessuna versione disponibile.' });
    }

    /** Una scheda per trimestre dell'anno, con lo stato della configurazione. */
    mostraTrimestri() {
        const { tabella, titoloPeriodo } = this.dom;
        tabella.replaceChildren();
        for (const numero of NUMERI_TRIMESTRE) {
            const trimestre = { anno: this.periodo.anno, numero };
            const esistente = this.assegnazione(trimestre);
            const stato = STATI_TRIMESTRE[esistente?.stato === 'LEGACY' ? 'LEGACY' : esistente ? 'PUBBLICATA' : 'NESSUNA'];
            const voce = el('li');
            const scegli = pulsante(null, 'trimestre-scheda');
            scegli.dataset.stato = stato.classe;
            scegli.setAttribute('aria-pressed', String(numero === this.periodo.numero));
            scegli.addEventListener('click', async () => {
                if (this.inCorso || numero === this.periodo.numero || !await this.lasciaBozza()) return;
                this.periodo = trimestre;
                this.mostraPeriodo();
                titoloPeriodo.focus();
            });
            scegli.append(el('span', numero + 'º trimestre', 'trimestre-nome'),
                el('span', MESI_TRIMESTRE[numero - 1], 'trimestre-mesi'),
                el('span', stato.testo, 'trimestre-stato'),
                el('span', esistente?.descrizione ?? 'Nessuna versione scelta', 'trimestre-versione'));
            voce.append(scegli);
            tabella.append(voce);
        }
    }

    /** Versione in uso nel trimestre o, se manca, l'invito a crearne o riusarne una. */
    mostraVersioneAssegnata(assegnata) {
        const contenitore = this.dom.assegnata;
        contenitore.replaceChildren();
        contenitore.hidden = false;
        if (assegnata) {
            const versione = this.versioni.find(v => v.id === assegnata.versioneId);
            const intestazione = el('p', null, 'versione-in-uso');
            intestazione.append(el('span', 'Versione in uso'), el('strong', assegnata.descrizione));
            contenitore.append(intestazione);
            if (versione?.voci.length) contenitore.append(elencoVoci(versione));
            contenitore.append(el('p', assegnata.stato === 'LEGACY'
                ? 'Categorie del tracciato iniziale, valide per i trimestri già rendicontati.'
                : 'Le categorie pubblicate per questo trimestre non si possono più cambiare.', 'picus-meta'));
            return;
        }
        const vuoto = el('div', null, 'categorie-vuoto');
        vuoto.append(el('strong', 'Questo trimestre non ha ancora categorie.'),
            el('p', this.versioni.some(v => v.stato === 'PUBBLICATA')
                ? 'Riusa una versione già pubblicata oppure modifica le categorie partendo dalle ultime usate.'
                : 'Crea le categorie partendo dalle ultime usate, poi pubblicale per il trimestre.'));
        contenitore.append(vuoto);
    }

    mostraPeriodo() {
        const { titoloPeriodo, riusa, modifica, azioni, formBozza, formPubblica, selezionato, archivio } = this.dom;
        const assegnata = this.assegnazione(this.periodo);
        this.mostraTrimestri();
        titoloPeriodo.textContent = NOMI_TRACCIATI[this.tracciato] + ' · ' + nomePeriodo(this.periodo);
        this.mostraVersioneAssegnata(assegnata);
        riusa.hidden = !this.versioni.some(v => v.stato === 'PUBBLICATA');
        modifica.className = riusa.hidden ? 'btn btn-primary' : 'btn btn-secondary';
        modifica.textContent = riusa.hidden ? 'Crea categorie' : 'Modifica categorie';
        azioni.hidden = Boolean(assegnata);
        formBozza.hidden = formPubblica.hidden = true;
        this.bozza = null;
        this.bozzaModificata = false;
        selezionato.hidden = archivio.hidden = false;
        this.mostraArchivio(!assegnata);
    }

    async caricaPiano() {
        if (this.inCorso) return;
        const { riprova, esito, tabella, selezionato, archivio } = this.dom;
        this.occupa(true);
        this.caricamentoTentato = true;
        riprova.hidden = true;
        esito.textContent = 'Caricamento dei trimestri…';
        try {
            [this.piano, this.versioni] = await Promise.all([api(this.percorso() + '/configurazioni'), api(this.percorso() + '/versioni')]);
            this.mostraPeriodo();
            esito.textContent = '';
        } catch (errore) {
            this.piano = null;
            tabella.replaceChildren();
            selezionato.hidden = archivio.hidden = true;
            esito.textContent = errore.message;
            riprova.hidden = false;
            // Con le impostazioni richiuse la lettura riparte da sola al prossimo sblocco.
            if (errore?.codice === CODICE_IMPOSTAZIONI_BLOCCATE) this.caricamentoTentato = false;
        } finally {
            this.occupa(false);
        }
    }

    async cambiaAnno() {
        const anno = Number(this.dom.anno.value);
        if (anno === this.periodo.anno) return;
        if (this.inCorso || !Number.isInteger(anno) || anno < 2000 || anno > 2100 || !await this.lasciaBozza()) {
            this.dom.anno.value = this.periodo.anno;
            return;
        }
        this.periodo = { anno, numero: this.periodo.numero };
        if (this.piano) this.mostraPeriodo();
    }

    async cambiaTracciato() {
        const { tracciato, selezionato, archivio, tabella } = this.dom;
        const scelto = tracciato.value;
        if (this.inCorso || !await this.lasciaBozza()) {
            tracciato.value = this.tracciato;
            return;
        }
        this.tracciato = scelto;
        selezionato.hidden = archivio.hidden = true;
        tabella.replaceChildren();
        await this.caricaPiano();
    }

    apriPubblicazione(versioneId, includiBozza = false) {
        const { formPubblica, azioni, formBozza, assegnata, esitoPubblica } = this.dom;
        const scelte = this.versioni.filter(v => v.stato === 'PUBBLICATA' || (includiBozza && v.id === versioneId));
        const select = formPubblica.elements.versioneId;
        select.replaceChildren(...scelte.map(v => {
            const opzione = el('option', v.descrizione);
            opzione.value = v.id;
            return opzione;
        }));
        select.value = scelte.some(v => v.id === versioneId) ? versioneId : scelte[0]?.id ?? '';
        azioni.hidden = formBozza.hidden = assegnata.hidden = true;
        formPubblica.hidden = false;
        esitoPubblica.textContent = includiBozza ? 'Bozza salvata.' : '';
        queueMicrotask(() => select.focus());
    }

    async salvaBozza() {
        const { formBozza, esitoBozza, voci } = this.dom;
        if (this.inCorso || formBozza.hidden) return;
        this.occupa(true);
        esitoBozza.textContent = '';
        try {
            const descrizione = formBozza.elements.descrizioneVersione.value.trim();
            const elenco = Array.from(voci.children).map((riga, ordine) => ({
                codice: riga.querySelector('input[name="voceCodice"]').value || undefined,
                descrizione: riga.querySelector('input[name="voceDescrizione"]').value.trim(),
                definizione: riga.querySelector('textarea[name="voceDefinizione"]').value.trim(),
                ordine
            }));
            const url = this.percorso() + '/bozze' + (this.bozza ? '/' + encodeURIComponent(this.bozza.id) : '');
            const salvata = await api(url, {
                method: this.bozza ? 'PUT' : 'POST',
                body: { versioneRecord: this.bozza?.versioneRecord, descrizione, voci: elenco }
            });
            this.versioni = [salvata, ...this.versioni.filter(v => v.id !== salvata.id)];
            this.bozzaModificata = false;
            this.mostraArchivio(true);
            this.apriPubblicazione(salvata.id, true);
        } catch (errore) {
            const dettagli = Object.values(errore.campi ?? {}).join(' ');
            esitoBozza.textContent = [errore.message, dettagli].filter(Boolean).join(' ');
        } finally {
            this.occupa(false);
        }
    }

    /** Riepilogo delle differenze e, alla prima pubblicazione del tracciato, dei trimestri che restano chiusi. */
    confermaPubblicazione(versione) {
        const primaPubblicazione = !this.piano.assegnazioni.some(a => a.stato === 'PUBBLICATA');
        const dettagli = riepilogoDifferenze(this.basePerPeriodo(), versione);
        if (primaPubblicazione) dettagli.append(riepilogoImpatto(this.piano.assegnazioni, this.piano.periodiConInvii, this.periodo));
        return confermaOperazione({
            titolo: primaPubblicazione ? 'Prima pubblicazione del tracciato' : 'Controlla pubblicazione',
            richiesta: NOMI_TRACCIATI[this.tracciato] + ' · ' + nomePeriodo(this.periodo),
            testo: 'Versione «' + versione.descrizione + '». L’assegnazione è definitiva.',
            dettagli,
            azione: 'Pubblica per il trimestre'
        });
    }

    /** Si rileggono piano e versioni prima di chiedere conferma: un altro operatore può aver già configurato il trimestre. */
    async pubblica() {
        const { formPubblica, esitoPubblica, esito, titoloPeriodo } = this.dom;
        const id = formPubblica.elements.versioneId.value;
        if (this.inCorso || formPubblica.hidden || !id) return;
        this.occupa(true);
        esitoPubblica.textContent = '';
        try {
            const url = this.percorso() + '/versioni/' + encodeURIComponent(id);
            const [aggiornato, versione, versioniCorrenti] = await Promise.all([
                api(this.percorso() + '/configurazioni'), api(url), api(this.percorso() + '/versioni')
            ]);
            this.piano = aggiornato;
            this.versioni = versioniCorrenti;
            if (this.assegnazione(this.periodo)) {
                this.mostraPeriodo();
                esito.textContent = 'Il trimestre ha già una configurazione.';
                titoloPeriodo.focus();
                return;
            }
            if (!await this.confermaPubblicazione(versione)) return;
            const { periodo } = this;
            const pubblicata = await api(url + '/pubblica', {
                method: 'POST',
                body: { anno: periodo.anno, trimestre: periodo.numero, versioneRecord: versione.versioneRecord }
            });
            this.versioni = [pubblicata, ...this.versioni.filter(v => v.id !== pubblicata.id)];
            this.piano.assegnazioni.push({ periodo, versioneId: pubblicata.id, descrizione: pubblicata.descrizione, stato: 'PUBBLICATA' });
            this.mostraPeriodo();
            esito.textContent = 'Categorie pubblicate per il ' + nomePeriodo(periodo) + '.';
            titoloPeriodo.focus();
        } catch (errore) {
            esitoPubblica.textContent = errore.message;
        } finally {
            this.occupa(false);
        }
    }

    /** Annulla bozza o pubblicazione e torna al trimestre; per la bozza modificata chiede conferma. */
    async tornaAlPeriodo(conferma) {
        if (this.inCorso || (conferma && !await this.lasciaBozza())) return;
        this.mostraPeriodo();
        this.dom.titoloPeriodo.focus();
    }

    collega() {
        const { tracciato, anno, riprova, riusa, modifica, formBozza, formPubblica } = this.dom;
        tracciato.addEventListener('change', () => this.cambiaTracciato());
        anno.addEventListener('change', () => this.cambiaAnno());
        riprova.addEventListener('click', () => this.caricaPiano());
        riusa.addEventListener('click', () => {
            if (!this.inCorso) this.apriPubblicazione(this.basePerPeriodo()?.id);
        });
        modifica.addEventListener('click', () => {
            if (!this.inCorso) this.apriEditor(null, this.basePerPeriodo());
        });
        formBozza.addEventListener('input', () => { this.bozzaModificata = true; });
        byId('aggiungi-voce-bozza-opt').addEventListener('click', () => {
            if (this.inCorso) return;
            this.bozzaModificata = true;
            this.aggiungiVoce().querySelector('input').focus();
        });
        byId('annulla-modifica-bozza-opt').addEventListener('click', () => this.tornaAlPeriodo(true));
        byId('annulla-pubblicazione-categorie').addEventListener('click', () => this.tornaAlPeriodo(false));
        formBozza.addEventListener('submit', event => {
            event.preventDefault();
            return this.salvaBozza();
        });
        formPubblica.addEventListener('submit', event => {
            event.preventDefault();
            return this.pubblica();
        });
        return () => { if (!this.caricamentoTentato) return this.caricaPiano(); };
    }
}

/**
 * Collega il pannello Categorie delle Impostazioni Banco.
 *
 * @returns {() => Promise<void> | undefined} carica i trimestri la prima volta che il pannello si apre
 */
export function collegaCategorie() {
    return new CategorieTracciato().collega();
}
