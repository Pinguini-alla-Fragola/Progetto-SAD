import { api } from './area-client.js';
import { confermaOperazione } from './conferma.js';
import { el } from './dom.js';
import { formattaDataOra } from './formato-data.js';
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

function pulsante(testo, classe = 'btn btn-secondary btn-sm') {
    const nodo = el('button', testo, classe);
    nodo.type = 'button';
    return nodo;
}

function daIsoALocaleInput(iso) {
    if (!iso) return '';
    const data = new Date(iso);
    if (Number.isNaN(data.getTime())) return '';
    const dueCifre = n => String(n).padStart(2, '0');
    return [data.getFullYear(), dueCifre(data.getMonth() + 1), dueCifre(data.getDate())].join('-')
        + 'T' + [dueCifre(data.getHours()), dueCifre(data.getMinutes())].join(':');
}

/** Stato delle rettifiche come titolo breve, frase di spiegazione e tono del riquadro. */
function descriviRettifiche({ correzioniAbilitate, scadenzaCorrezioni }) {
    if (!correzioniAbilitate) {
        return { stato: 'chiuse', titolo: 'Rettifiche chiuse',
            testo: 'Rettifiche dei conteggi OPT disattivate: i conteggi inviati non si possono correggere.' };
    }
    if (!scadenzaCorrezioni) {
        return { stato: 'aperte', titolo: 'Rettifiche aperte',
            testo: 'Conteggi OPT correggibili senza scadenza.' };
    }
    const scadenza = formattaDataOra(scadenzaCorrezioni);
    return Date.parse(scadenzaCorrezioni) <= Date.now()
        ? { stato: 'scadute', titolo: 'Finestra di rettifica scaduta',
            testo: 'Finestra di rettifica scaduta il ' + scadenza + ' (ora di Roma).' }
        : { stato: 'aperte', titolo: 'Rettifiche aperte fino al ' + scadenza,
            testo: 'Conteggi OPT correggibili fino al ' + scadenza + ' (ora di Roma).' };
}

function collegaRettifiche() {
    const form = byId('config-correzioni-opt');
    const esito = byId('config-correzioni-esito');
    const stato = byId('stato-correzioni-opt');
    const titolo = byId('titolo-correzioni-opt');
    const riquadro = byId('riquadro-correzioni-opt');
    const modifica = byId('modifica-regole-correzioni-opt');
    const riprova = byId('riprova-regole-correzioni-opt');
    const annulla = byId('annulla-regole-correzioni-opt');
    const ricarica = byId('ricarica-regole-correzioni-opt');
    const salva = form.querySelector('button[type="submit"]');
    const campi = form.querySelector('fieldset');
    const endpoint = '/api/monitoraggio/configurazione-opt';
    let regole = null;
    // Revisione delle regole da cui partono i valori del form: cambia solo quando valori e revisione si leggono insieme.
    let revisioneForm = null;
    // Dopo un 409 il form non si salva finché l'utente non ricarica le regole.
    let conflitto = false;
    let inCorso = false;
    let caricamentoTentato = false;

    const mostraRegole = aggiornate => {
        regole = aggiornate;
        const descrizione = descriviRettifiche(regole);
        stato.textContent = descrizione.testo;
        if (titolo) titolo.textContent = descrizione.titolo;
        if (riquadro) riquadro.dataset.stato = descrizione.stato;
        modifica.disabled = false;
    };
    // La scadenza conta solo se le rettifiche sono consentite.
    const aggiornaScadenza = () => {
        form.elements.scadenzaCorrezioni.disabled = !form.elements.correzioniAbilitate.checked;
    };
    form.elements.correzioniAbilitate.addEventListener?.('change', aggiornaScadenza);
    const riempiForm = () => {
        form.elements.correzioniAbilitate.checked = regole.correzioniAbilitate;
        form.elements.scadenzaCorrezioni.value = daIsoALocaleInput(regole.scadenzaCorrezioni);
        revisioneForm = regole.versioneRecord;
        aggiornaScadenza();
    };
    const segnalaConflitto = attivo => {
        conflitto = attivo;
        ricarica.hidden = !attivo;
        salva.disabled = attivo;
    };

    const carica = async () => {
        if (inCorso) return;
        inCorso = true;
        caricamentoTentato = true;
        stato.textContent = 'Caricamento delle regole…';
        esito.textContent = '';
        riprova.hidden = true;
        try {
            mostraRegole(await api(endpoint));
        } catch (errore) {
            stato.textContent = '';
            esito.textContent = errore.message;
            riprova.hidden = false;
        } finally {
            inCorso = false;
        }
    };

    const chiudi = () => {
        form.hidden = true;
        modifica.setAttribute('aria-expanded', 'false');
        modifica.focus();
    };
    modifica.addEventListener('click', () => {
        if (inCorso || !regole) return;
        if (!form.hidden) {
            chiudi();
            return;
        }
        // Durante un conflitto il form riapre le scelte rimaste in sospeso, con il loro avviso.
        if (!conflitto) {
            esito.textContent = '';
            riempiForm();
        }
        form.hidden = false;
        modifica.setAttribute('aria-expanded', 'true');
        form.elements.correzioniAbilitate.focus();
    });
    riprova.addEventListener('click', carica);
    annulla.addEventListener('click', () => {
        if (!inCorso) chiudi();
    });
    form.addEventListener('submit', async event => {
        event.preventDefault();
        if (inCorso || form.hidden || conflitto) return;
        inCorso = true;
        campi.disabled = salva.disabled = annulla.disabled = true;
        esito.textContent = '';
        try {
            const scadenza = form.elements.correzioniAbilitate.checked ? form.elements.scadenzaCorrezioni.value : '';
            mostraRegole(await api(endpoint, {
                method: 'PUT',
                body: {
                    correzioniAbilitate: form.elements.correzioniAbilitate.checked,
                    scadenzaCorrezioni: scadenza ? new Date(scadenza).toISOString() : null,
                    // La revisione da cui partono i valori: il server rifiuta con 409 regole nel frattempo cambiate.
                    versioneRecord: revisioneForm
                }
            }));
            chiudi();
            esito.textContent = 'Regole aggiornate.';
        } catch (errore) {
            if (errore.stato === 409) {
                segnalaConflitto(true);
                esito.textContent = 'Le regole sono cambiate dopo che le hai aperte e le tue scelte non sono state '
                    + 'salvate. Ricarica le regole per vedere quelle in vigore, poi ripeti le modifiche.';
            } else {
                esito.textContent = errore.message;
            }
        } finally {
            campi.disabled = annulla.disabled = inCorso = false;
            salva.disabled = conflitto;
            aggiornaScadenza();
        }
    });
    // Valori e revisione si sostituiscono insieme: un salvataggio non può riportare scelte lette su regole superate.
    ricarica.addEventListener('click', async () => {
        if (inCorso || !conflitto) return;
        inCorso = true;
        ricarica.disabled = annulla.disabled = true;
        esito.textContent = 'Caricamento delle regole…';
        try {
            mostraRegole(await api(endpoint));
            riempiForm();
            segnalaConflitto(false);
            esito.textContent = 'Regole ricaricate: controlla i valori e salva di nuovo.';
            form.elements.correzioniAbilitate.focus();
        } catch (errore) {
            esito.textContent = errore.message;
        } finally {
            ricarica.disabled = annulla.disabled = inCorso = false;
        }
    });

    return () => { if (!caricamentoTentato) return carica(); };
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

function collegaCategorie() {
    const tracciatoEl = byId('tracciato-configurazione-categorie');
    const annoEl = byId('anno-configurazione-categorie');
    const tabella = byId('categorie-trimestri');
    const esito = byId('categorie-esito');
    const selezionato = byId('categorie-periodo');
    const titoloPeriodo = byId('categorie-periodo-titolo');
    const assegnataEl = byId('categorie-versione-assegnata');
    const azioni = byId('categorie-azioni');
    const riusa = byId('riusa-categorie');
    const modifica = byId('modifica-categorie');
    const formBozza = byId('bozza-tm-opt');
    const esitoBozza = byId('bozza-tm-opt-esito');
    const vociBox = byId('voci-bozza-tm-opt');
    const origineBozza = byId('origine-bozza-tracciato');
    const formPubblica = byId('pubblica-tm-opt');
    const esitoPubblica = byId('pubblica-tm-opt-esito');
    const archivio = byId('categorie-archivio');
    const listaVersioni = byId('versioni-tm-opt-lista');
    const riprova = byId('aggiorna-versioni-tm-opt');

    const iniziale = ultimoTrimestreConcluso();
    let periodo = { anno: iniziale.anno, numero: iniziale.trimestre };
    let tracciato = tracciatoEl.value;
    let piano = null;
    let versioni = [];
    let bozza = null;
    let bozzaModificata = false;
    let inCorso = false;
    let caricamentoTentato = false;
    annoEl.value = periodo.anno;

    const percorso = () => '/api/monitoraggio/tracciati/' + encodeURIComponent(tracciato);
    const assegnazione = trimestre => piano.assegnazioni.find(a => indicePeriodo(a.periodo) === indicePeriodo(trimestre));
    const basePerPeriodo = () => {
        const precedenti = piano.assegnazioni
            .filter(a => indicePeriodo(a.periodo) < indicePeriodo(periodo))
            .sort((a, b) => indicePeriodo(b.periodo) - indicePeriodo(a.periodo));
        return versioni.find(v => v.id === precedenti[0]?.versioneId) ?? versioni.find(v => v.stato === 'LEGACY');
    };

    function occupa(occupato) {
        inCorso = occupato;
        tracciatoEl.disabled = annoEl.disabled = riprova.disabled = occupato;
        for (const form of [formBozza, formPubblica]) {
            for (const controllo of form.querySelectorAll('input, textarea, select, button')) {
                controllo.disabled = occupato;
            }
        }
        if (!occupato) aggiornaRimozione();
    }

    async function lasciaBozza() {
        if (formBozza.hidden || !bozzaModificata) return true;
        return confermaOperazione({
            titolo: 'Abbandonare le modifiche alla bozza?',
            richiesta: nomePeriodo(periodo),
            testo: 'Le modifiche apportate dopo l’ultimo salvataggio andranno perse.',
            azione: 'Abbandona modifiche'
        });
    }

    function aggiornaRimozione() {
        for (const bottone of vociBox.querySelectorAll('.rimuovi-voce-bozza')) {
            bottone.disabled = inCorso || vociBox.childElementCount <= 1;
        }
    }

    function aggiungiVoce(voce = {}) {
        const riga = el('li', null, 'categoria-bozza');
        const testa = el('div', null, 'categoria-bozza-testa');
        const codice = el('details', null, 'categoria-codice');
        const campoCodice = campoCategoria('Codice categoria', 'voceCodice', voce.codice, false);
        campoCodice.querySelector('input').readOnly = true;
        codice.append(el('summary', 'Codice tecnico'), campoCodice);
        if (!voce.codice) codice.append(el('p', 'Il codice viene assegnato al salvataggio.', 'picus-meta'));
        const rimuovi = pulsante('Rimuovi', 'btn btn-ghost btn-sm rimuovi-voce-bozza');
        rimuovi.addEventListener('click', () => {
            if (inCorso || vociBox.childElementCount <= 1) return;
            riga.remove();
            bozzaModificata = true;
            aggiornaRimozione();
        });
        testa.append(el('span', null, 'categoria-bozza-numero'), rimuovi);
        const campi = el('div', null, 'categoria-bozza-campi');
        campi.append(campoCategoria('Nome', 'voceDescrizione', voce.descrizione),
            campoCategoria('Come si conta', 'voceDefinizione', voce.definizione));
        riga.append(testa, campi, codice);
        vociBox.append(riga);
        aggiornaRimozione();
        return riga;
    }

    function apriEditor(versione, sorgente) {
        bozza = versione;
        bozzaModificata = false;
        formPubblica.hidden = true;
        azioni.hidden = assegnataEl.hidden = true;
        formBozza.hidden = false;
        esitoBozza.textContent = '';
        origineBozza.hidden = !sorgente?.voci.length;
        origineBozza.textContent = sorgente?.voci.length
            ? 'Categorie copiate da «' + sorgente.descrizione + '».' : '';
        formBozza.elements.descrizioneVersione.value = versione?.descrizione ?? 'Categorie ' + nomePeriodo(periodo);
        const voci = [...(versione?.voci ?? sorgente?.voci ?? [])].sort((a, b) => a.ordine - b.ordine);
        vociBox.replaceChildren();
        for (const voce of voci) aggiungiVoce(voce);
        if (!voci.length) aggiungiVoce();
        queueMicrotask(() => formBozza.elements.descrizioneVersione.focus());
    }

    async function apriBozza(versione) {
        if (inCorso || assegnazione(periodo) || !await lasciaBozza()) return;
        occupa(true);
        try {
            const aggiornata = await api(percorso() + '/versioni/' + encodeURIComponent(versione.id));
            if (aggiornata.stato !== 'BOZZA') {
                mostraPeriodo();
                esito.textContent = 'La versione è già pubblicata.';
                return;
            }
            apriEditor(aggiornata);
        } catch (errore) {
            esito.textContent = errore.message;
        } finally {
            occupa(false);
        }
    }

    function mostraArchivio(configurabile) {
        const righe = versioni.map(versione => {
            const riga = el('article', null, 'account-row');
            const identita = el('div', null, 'account-identity');
            const dettagli = el('details');
            dettagli.append(el('summary', 'Codice versione'), el('span', versione.codiceVersione));
            identita.append(el('strong', versione.descrizione), dettagli);
            const stato = { BOZZA: 'Bozza', PUBBLICATA: 'Pubblicata', LEGACY: 'Storica' }[versione.stato];
            const azioniVersione = el('div', null, 'picus-actions');
            if (configurabile && versione.stato === 'BOZZA') {
                const apri = pulsante('Riprendi bozza');
                apri.addEventListener('click', () => apriBozza(versione));
                azioniVersione.append(apri);
            }
            riga.append(identita, el('span', stato), azioniVersione);
            return riga;
        });
        renderList(listaVersioni, righe, { columns: ['Versione', 'Stato', 'Azioni'], empty: 'Nessuna versione disponibile.' });
    }

    function mostraPeriodo() {
        const assegnata = assegnazione(periodo);
        tabella.replaceChildren();
        for (const numero of NUMERI_TRIMESTRE) {
            const trimestre = { anno: periodo.anno, numero };
            const esistente = assegnazione(trimestre);
            const stato = STATI_TRIMESTRE[esistente?.stato === 'LEGACY' ? 'LEGACY' : esistente ? 'PUBBLICATA' : 'NESSUNA'];
            const voce = el('li');
            const scegli = pulsante(null, 'trimestre-scheda');
            scegli.dataset.stato = stato.classe;
            scegli.setAttribute('aria-pressed', String(numero === periodo.numero));
            scegli.addEventListener('click', async () => {
                if (inCorso || numero === periodo.numero || !await lasciaBozza()) return;
                periodo = trimestre;
                mostraPeriodo();
                titoloPeriodo.focus();
            });
            scegli.append(el('span', numero + 'º trimestre', 'trimestre-nome'),
                el('span', MESI_TRIMESTRE[numero - 1], 'trimestre-mesi'),
                el('span', stato.testo, 'trimestre-stato'),
                el('span', esistente?.descrizione ?? 'Nessuna versione scelta', 'trimestre-versione'));
            voce.append(scegli);
            tabella.append(voce);
        }
        titoloPeriodo.textContent = NOMI_TRACCIATI[tracciato] + ' · ' + nomePeriodo(periodo);
        assegnataEl.replaceChildren();
        assegnataEl.hidden = false;
        if (assegnata) {
            const versione = versioni.find(v => v.id === assegnata.versioneId);
            const intestazione = el('p', null, 'versione-in-uso');
            intestazione.append(el('span', 'Versione in uso'), el('strong', assegnata.descrizione));
            assegnataEl.append(intestazione);
            if (versione?.voci.length) {
                const lista = el('ol', null, 'categorie-in-uso');
                for (const voce of [...versione.voci].sort((a, b) => a.ordine - b.ordine)) {
                    const riga = el('li');
                    riga.append(el('strong', voce.descrizione));
                    if (voce.definizione && voce.definizione !== voce.descrizione) riga.append(el('span', voce.definizione));
                    lista.append(riga);
                }
                assegnataEl.append(lista);
            }
            assegnataEl.append(el('p', assegnata.stato === 'LEGACY'
                ? 'Categorie del tracciato iniziale, valide per i trimestri già rendicontati.'
                : 'Le categorie pubblicate per questo trimestre non si possono più cambiare.', 'picus-meta'));
        } else {
            const vuoto = el('div', null, 'categorie-vuoto');
            vuoto.append(el('strong', 'Questo trimestre non ha ancora categorie.'),
                el('p', versioni.some(v => v.stato === 'PUBBLICATA')
                    ? 'Riusa una versione già pubblicata oppure modifica le categorie partendo dalle ultime usate.'
                    : 'Crea le categorie partendo dalle ultime usate, poi pubblicale per il trimestre.'));
            assegnataEl.append(vuoto);
        }
        riusa.hidden = !versioni.some(v => v.stato === 'PUBBLICATA');
        modifica.className = riusa.hidden ? 'btn btn-primary' : 'btn btn-secondary';
        modifica.textContent = riusa.hidden ? 'Crea categorie' : 'Modifica categorie';
        azioni.hidden = Boolean(assegnata);
        formBozza.hidden = formPubblica.hidden = true;
        bozza = null;
        bozzaModificata = false;
        selezionato.hidden = archivio.hidden = false;
        mostraArchivio(!assegnata);
    }

    async function caricaPiano() {
        if (inCorso) return;
        occupa(true);
        caricamentoTentato = true;
        riprova.hidden = true;
        esito.textContent = 'Caricamento dei trimestri…';
        try {
            [piano, versioni] = await Promise.all([api(percorso() + '/configurazioni'), api(percorso() + '/versioni')]);
            mostraPeriodo();
            esito.textContent = '';
        } catch (errore) {
            piano = null;
            tabella.replaceChildren();
            selezionato.hidden = archivio.hidden = true;
            esito.textContent = errore.message;
            riprova.hidden = false;
        } finally {
            occupa(false);
        }
    }

    async function cambiaAnno() {
        const anno = Number(annoEl.value);
        if (anno === periodo.anno) return;
        if (inCorso || !Number.isInteger(anno) || anno < 2000 || anno > 2100 || !await lasciaBozza()) {
            annoEl.value = periodo.anno;
            return;
        }
        periodo = { anno, numero: periodo.numero };
        if (piano) mostraPeriodo();
    }

    function apriPubblicazione(versioneId, includiBozza = false) {
        const scelte = versioni.filter(v => v.stato === 'PUBBLICATA' || (includiBozza && v.id === versioneId));
        const select = formPubblica.elements.versioneId;
        select.replaceChildren(...scelte.map(v => {
            const opzione = el('option', v.descrizione);
            opzione.value = v.id;
            return opzione;
        }));
        select.value = scelte.some(v => v.id === versioneId) ? versioneId : scelte[0]?.id ?? '';
        azioni.hidden = formBozza.hidden = assegnataEl.hidden = true;
        formPubblica.hidden = false;
        esitoPubblica.textContent = includiBozza ? 'Bozza salvata.' : '';
        queueMicrotask(() => select.focus());
    }

    tracciatoEl.addEventListener('change', async () => {
        const scelto = tracciatoEl.value;
        if (inCorso || !await lasciaBozza()) {
            tracciatoEl.value = tracciato;
            return;
        }
        tracciato = scelto;
        selezionato.hidden = archivio.hidden = true;
        tabella.replaceChildren();
        await caricaPiano();
    });
    annoEl.addEventListener('change', cambiaAnno);
    riprova.addEventListener('click', caricaPiano);
    riusa.addEventListener('click', () => {
        if (!inCorso) apriPubblicazione(basePerPeriodo()?.id);
    });
    modifica.addEventListener('click', () => {
        if (!inCorso) apriEditor(null, basePerPeriodo());
    });
    formBozza.addEventListener('input', () => { bozzaModificata = true; });
    byId('aggiungi-voce-bozza-opt').addEventListener('click', () => {
        if (inCorso) return;
        bozzaModificata = true;
        aggiungiVoce().querySelector('input').focus();
    });
    byId('annulla-modifica-bozza-opt').addEventListener('click', async () => {
        if (!inCorso && await lasciaBozza()) {
            mostraPeriodo();
            titoloPeriodo.focus();
        }
    });
    byId('annulla-pubblicazione-categorie').addEventListener('click', () => {
        if (inCorso) return;
        mostraPeriodo();
        titoloPeriodo.focus();
    });
    formBozza.addEventListener('submit', async event => {
        event.preventDefault();
        if (inCorso || formBozza.hidden) return;
        occupa(true);
        esitoBozza.textContent = '';
        try {
            const descrizione = formBozza.elements.descrizioneVersione.value.trim();
            const voci = Array.from(vociBox.children).map((riga, ordine) => ({
                codice: riga.querySelector('input[name="voceCodice"]').value || undefined,
                descrizione: riga.querySelector('input[name="voceDescrizione"]').value.trim(),
                definizione: riga.querySelector('textarea[name="voceDefinizione"]').value.trim(),
                ordine
            }));
            const url = percorso() + '/bozze' + (bozza ? '/' + encodeURIComponent(bozza.id) : '');
            const salvata = await api(url, {
                method: bozza ? 'PUT' : 'POST',
                body: { versioneRecord: bozza?.versioneRecord, descrizione, voci }
            });
            versioni = [salvata, ...versioni.filter(v => v.id !== salvata.id)];
            bozzaModificata = false;
            mostraArchivio(true);
            apriPubblicazione(salvata.id, true);
        } catch (errore) {
            const dettagli = Object.values(errore.campi ?? {}).join(' ');
            esitoBozza.textContent = [errore.message, dettagli].filter(Boolean).join(' ');
        } finally {
            occupa(false);
        }
    });

    formPubblica.addEventListener('submit', async event => {
        event.preventDefault();
        const id = formPubblica.elements.versioneId.value;
        if (inCorso || formPubblica.hidden || !id) return;
        occupa(true);
        esitoPubblica.textContent = '';
        try {
            const url = percorso() + '/versioni/' + encodeURIComponent(id);
            const [aggiornato, versione, versioniCorrenti] = await Promise.all([
                api(percorso() + '/configurazioni'), api(url), api(percorso() + '/versioni')
            ]);
            piano = aggiornato;
            versioni = versioniCorrenti;
            if (assegnazione(periodo)) {
                mostraPeriodo();
                esito.textContent = 'Il trimestre ha già una configurazione.';
                titoloPeriodo.focus();
                return;
            }
            const primaPubblicazione = !piano.assegnazioni.some(a => a.stato === 'PUBBLICATA');
            const dettagli = riepilogoDifferenze(basePerPeriodo(), versione);
            if (primaPubblicazione) dettagli.append(riepilogoImpatto(piano.assegnazioni, piano.periodiConInvii, periodo));
            const confermata = await confermaOperazione({
                titolo: primaPubblicazione ? 'Prima pubblicazione del tracciato' : 'Controlla pubblicazione',
                richiesta: NOMI_TRACCIATI[tracciato] + ' · ' + nomePeriodo(periodo),
                testo: 'Versione «' + versione.descrizione + '». L’assegnazione è definitiva.',
                dettagli,
                azione: 'Pubblica per il trimestre'
            });
            if (!confermata) return;
            const pubblicata = await api(url + '/pubblica', {
                method: 'POST',
                body: { anno: periodo.anno, trimestre: periodo.numero, versioneRecord: versione.versioneRecord }
            });
            versioni = [pubblicata, ...versioni.filter(v => v.id !== pubblicata.id)];
            piano.assegnazioni.push({ periodo, versioneId: pubblicata.id, descrizione: pubblicata.descrizione,
                stato: 'PUBBLICATA' });
            mostraPeriodo();
            esito.textContent = 'Categorie pubblicate per il ' + nomePeriodo(periodo) + '.';
            titoloPeriodo.focus();
        } catch (errore) {
            esitoPubblica.textContent = errore.message;
        } finally {
            occupa(false);
        }
    });

    return () => { if (!caricamentoTentato) return caricaPiano(); };
}

/** Collega i pannelli Categorie e Rettifiche delle Impostazioni Banco. */
export async function initImpostazioniMonitoraggioBanco() {
    const impostazioni = byId('impostazioni');
    const categorie = byId('impostazioni-categorie');
    const rettifiche = byId('impostazioni-rettifiche');
    if (!impostazioni || !categorie || !rettifiche) return;

    const caricaCategorie = collegaCategorie();
    const caricaRettifiche = collegaRettifiche();
    const caricaPannelloVisibile = () => {
        if (impostazioni.hidden) return;
        if (!categorie.hidden) return caricaCategorie();
        if (!rettifiche.hidden) return caricaRettifiche();
    };
    if (typeof MutationObserver !== 'undefined') {
        const osservatore = new MutationObserver(caricaPannelloVisibile);
        for (const pannello of [impostazioni, categorie, rettifiche]) {
            osservatore.observe(pannello, { attributes: true, attributeFilter: ['hidden'] });
        }
    }
    await caricaPannelloVisibile();
}
