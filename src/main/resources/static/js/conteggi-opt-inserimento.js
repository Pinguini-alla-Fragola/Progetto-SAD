import { api } from './area-client.js';
import { leggiCategorie } from './conteggi-categorie.js';
import { CatalogoConteggi } from './conteggi-catalogo.js';
import { collegaConsultazioneOpt } from './conteggi-opt-consultazione.js';
import { opzione, SceltaMisura } from './conteggi-scelta-misura.js';
import { registraErrore, ripiega } from './registro-errori.js';

const MASSIMO_CONTEGGIO = 9_223_372_036_854_775_807n;

export function valoreConteggio(testo) {
    if (!/^[0-9]{1,19}$/.test(testo)) {
        throw new Error('Inserisci un conteggio intero non negativo con al massimo 19 cifre.');
    }
    const valore = BigInt(testo);
    if (valore > MASSIMO_CONTEGGIO) {
        throw new Error('Il conteggio supera il limite di 9223372036854775807.');
    }
    return valore <= BigInt(Number.MAX_SAFE_INTEGER) ? Number(valore) : valore.toString();
}

/** Voci del trimestre nel menu di una riga; si conserva la voce scelta se è ancora pubblicata. */
function popolaSelectCategorie(select, categorie, preservaValore = true) {
    const corrente = preservaValore ? String(select.value ?? '').trim() : '';
    const presente = Boolean(corrente && categorie.some(c => c.codice === corrente));
    const opzioni = [];
    if (categorie.length === 0) {
        opzioni.push(opzione('', 'Nessuna categoria disponibile per il trimestre'));
    } else {
        if (!presente) opzioni.push(opzione('', 'Seleziona una voce'));
        for (const cat of categorie) opzioni.push(opzione(cat.codice, cat.descrizione));
    }
    select.replaceChildren(...opzioni);
    select.value = presente ? corrente : '';
}

function campo(titolo, controllo) {
    const label = document.createElement('label');
    label.className = 'campo';
    const testo = document.createElement('span');
    testo.textContent = titolo;
    label.append(testo, controllo);
    return label;
}

/**
 * Con una sola riga il pulsante Rimuovi sparisce: il modulo ha sempre almeno una voce. In una correzione le voci già
 * inviate non si tolgono: il salvataggio non cancella conteggi, per azzerarne uno si indica 0.
 */
function aggiornaRimozione(voci) {
    const ultimaVoce = voci.childElementCount === 1;
    for (const pulsante of voci.querySelectorAll('.rimuovi-voce')) {
        pulsante.hidden = ultimaVoce || pulsante.dataset.inviata === 'true';
    }
}

/**
 * Aggiunge una riga voce + conteggio e restituisce il menu della voce, per darle il focus. Una voce già inviata, in
 * una correzione, arriva con il suo valore e il menu bloccato.
 */
function aggiungiRigaVoce(modulo, inviata = null) {
    const { voci } = modulo;
    if (!voci) return undefined;
    const riga = document.createElement('div');
    riga.className = 'count-row';
    const select = document.createElement('select');
    select.className = 'form-control';
    select.name = 'voce';
    select.required = true;
    popolaSelectCategorie(select, modulo.categorie, false);
    const input = document.createElement('input');
    input.className = 'form-control';
    input.type = 'text';
    input.name = 'valore';
    input.inputMode = 'numeric';
    input.pattern = '[0-9]+';
    input.required = true;
    const rimuovi = document.createElement('button');
    rimuovi.type = 'button';
    rimuovi.className = 'btn btn-secondary btn-sm rimuovi-voce';
    rimuovi.textContent = 'Rimuovi';
    rimuovi.setAttribute('aria-label', 'Rimuovi voce');
    rimuovi.addEventListener('click', () => {
        const vicina = riga.nextElementSibling ?? riga.previousElementSibling;
        if (!vicina) return;
        riga.remove();
        aggiornaRimozione(voci);
        vicina.querySelector('select[name="voce"]').focus();
    });
    if (inviata) {
        select.value = inviata.voce;
        select.disabled = true;
        input.value = inviata.valore;
        rimuovi.dataset.inviata = 'true';
    }
    riga.append(campo('Voce', select), campo('Conteggio', input), rimuovi);
    voci.append(riga);
    aggiornaRimozione(voci);
    return select;
}

const esitoModulo = form => form?.querySelector?.('.form-submit .picus-esito') || form?.querySelector?.('.picus-esito');

function ripopolaVoci(modulo, preservaValore) {
    for (const sel of modulo.voci?.querySelectorAll?.('select[name="voce"]') ?? []) {
        popolaSelectCategorie(sel, modulo.categorie, preservaValore);
    }
}

/** Le voci dipendono dal trimestre: finché non arrivano quelle del periodo scelto il salvataggio resta bloccato. */
async function aggiornaCategoriePerPeriodo(modulo) {
    const { form, submit } = modulo;
    const annoVal = form?.elements?.anno?.value;
    const trimVal = form?.elements?.trimestre?.value;
    if (!annoVal || !trimVal) return;
    const richiesta = ++modulo.progressivoCategorie;
    modulo.categorieInCorso = true;
    modulo.categorieValide = false;
    if (submit) submit.disabled = true;
    const esito = esitoModulo(form);
    try {
        const nuove = await leggiCategorie(annoVal, trimVal);
        if (richiesta !== modulo.progressivoCategorie) return;
        if (Array.isArray(nuove)) {
            modulo.categorie = nuove;
            modulo.categorieValide = true;
            ripopolaVoci(modulo, true);
            if (esito) esito.textContent = nuove.length === 0 ? 'Nessuna categoria pubblicata per il trimestre selezionato.' : '';
        }
    } catch (err) {
        if (richiesta !== modulo.progressivoCategorie) return;
        modulo.categorie = [];
        modulo.categorieValide = false;
        ripopolaVoci(modulo, false);
        if (esito) esito.textContent = err?.message || 'Impossibile caricare le categorie del trimestre selezionato.';
    } finally {
        if (richiesta === modulo.progressivoCategorie) {
            modulo.categorieInCorso = false;
            if (submit) submit.disabled = !modulo.categorieValide;
        }
    }
}

/** Rilegge il catalogo; un errore lascia l'ultimo elenco valido e lo segnala sotto il menu delle misure. */
async function ricaricaCatalogo({ catalogo, scelta }) {
    const versione = ++catalogo.versione;
    const misure = await catalogo.leggi({ fresco: true }).catch(ripiega('Catalogo delle misure non aggiornato', () => null));
    if (versione !== catalogo.versione) return;
    if (Array.isArray(misure)) catalogo.aggiorna(misure);
    else scelta.segnalaErroreCatalogo();
}

/** Misura da salvare: con due campi distinti per la misura devono essere valorizzati entrambi. */
function misuraDaSalvare(form, select) {
    const rawSelect = select ? String(select.value ?? '').trim() : '';
    const rawElem = form.elements?.misuraId ? String(form.elements.misuraId.value ?? '').trim() : '';
    return (select && form.elements?.misuraId && form.elements.misuraId !== select)
        ? (rawSelect && rawElem ? rawSelect : '')
        : (rawSelect || rawElem);
}

/** Scrive il motivo per cui non si può ancora salvare; restituisce true se il salvataggio è bloccato. */
function salvataggioBloccato(modulo, esito, misuraValore) {
    const { scelta } = modulo;
    if (modulo.categorieInCorso || !modulo.categorieValide) {
        esito.textContent = 'Attendi il caricamento delle categorie valide per il trimestre selezionato.';
        return true;
    }
    if (scelta.bozzaOrfana || scelta.transizione) {
        esito.textContent = scelta.bozzaOrfana
            ? `I conteggi in bozza appartengono a «${scelta.bozzaOrfana.misuraNome}». Svuota i conteggi o annulla il cambio misura prima di salvare.`
            : 'Conferma il cambio misura prima di salvare i conteggi.';
        scelta.aggiornaStato();
        return true;
    }
    if (!misuraValore || !/^[1-9][0-9]*$/.test(misuraValore)) {
        esito.textContent = 'Seleziona una misura attiva prima di salvare i conteggi.';
        scelta.select?.focus?.();
        return true;
    }
    if (scelta.catalogoCaricato && !scelta.attive.has(misuraValore)) {
        esito.textContent = 'La misura selezionata non è più disponibile. Seleziona una misura attiva per continuare.';
        scelta.aggiornaStato();
        return true;
    }
    return false;
}

/** Un rifiuto per conflitto (finestra chiusa o scaduta) mostra il motivo scritto dal server. */
function messaggioRifiuto(err) {
    const testo = err.stato === 409 && err.messaggioServer ? err.messaggioServer : err.message;
    const dettagliCampi = Object.values(err.campi || {}).join(' ');
    return dettagliCampi ? `${testo} ${dettagliCampi}` : testo;
}

async function salvaConteggi(modulo) {
    const { form, scelta, voci, correzione } = modulo;
    const esito = esitoModulo(form);
    const submitBtn = form.querySelector('button[type="submit"]');
    esito.textContent = '';
    const misuraValore = misuraDaSalvare(form, scelta.select);
    if (salvataggioBloccato(modulo, esito, misuraValore)) return;
    const anno = Number(form.elements.anno.value);
    const trimestre = Number(form.elements.trimestre.value);
    const misuraId = Number(misuraValore);
    const partenza = correzione.istantanea();
    submitBtn.disabled = true;
    try {
        const righe = Array.from(voci.querySelectorAll('.count-row')).map(r => {
            const voce = String(r.querySelector('select[name="voce"]').value ?? '').trim();
            if (!voce) throw new Error('Seleziona la voce di ogni conteggio.');
            return { misuraId, voce, valore: valoreConteggio(r.querySelector('input[name="valore"]').value) };
        });
        await api('/api/monitoraggio/conteggi-opt', { method: 'POST', body: { anno, trimestre, voci: righe } });
    } catch (err) {
        void ricaricaCatalogo(modulo);
        if (correzione.cambiata(partenza)) {
            correzione.annuncia(`Conteggi del ${trimestre}º trimestre ${anno} non salvati: ${messaggioRifiuto(err)}`);
            return;
        }
        // Una correzione rifiutata resta aperta con i valori scritti: la OPT non perde il trimestre che stava correggendo.
        esito.textContent = messaggioRifiuto(err);
        return;
    } finally {
        submitBtn.disabled = false;
    }
    await concludiSalvataggio(modulo, partenza, { anno, trimestre });
}

/**
 * Dopo un salvataggio riuscito aggiorna il riepilogo. Se intanto la OPT ha annullato la correzione o ne ha aperta
 * un'altra, il modulo resta com'è e l'esito compare sopra il riepilogo: la risposta non chiude la correzione nuova.
 */
async function concludiSalvataggio({ form, correzione, aggiornaLista }, partenza, { anno, trimestre }) {
    const aggiorna = () => aggiornaLista(anno, trimestre);
    if (correzione.cambiata(partenza)) {
        await aggiorna();
        correzione.annuncia(partenza.attiva
            ? `Correzione dei conteggi del ${trimestre}º trimestre ${anno} salvata.`
            : `Conteggi del ${trimestre}º trimestre ${anno} salvati correttamente.`);
        return;
    }
    if (!partenza.attiva) {
        esitoModulo(form).textContent = 'Conteggi trimestrali salvati correttamente.';
        await aggiorna();
        return;
    }
    correzione.chiudi();
    esitoModulo(form).textContent = '';
    await correzione.tornaAllaConsultazione(aggiorna,
        `Correzione salvata: il riepilogo del ${trimestre}º trimestre ${anno} mostra i valori aggiornati.`);
}

/** Catalogo e voci si rileggono quando la OPT torna al modulo; il catalogo anche quando la pagina torna visibile. */
function collegaRiletture(modulo) {
    const rileggiTutto = () => {
        void ricaricaCatalogo(modulo);
        void aggiornaCategoriePerPeriodo(modulo);
    };
    const { form } = modulo;
    form?.elements?.anno?.addEventListener?.('change', () => aggiornaCategoriePerPeriodo(modulo));
    form?.elements?.trimestre?.addEventListener?.('change', () => aggiornaCategoriePerPeriodo(modulo));
    document.getElementById('conteggi-tab-compila')?.addEventListener?.('click', rileggiTutto);
    document.querySelector?.('#workspace-sidebar a[href="#monitoraggio"]')?.addEventListener?.('click', rileggiTutto);
    globalThis.window?.addEventListener?.('hashchange', () => {
        if (globalThis.location?.hash === '#monitoraggio') return ricaricaCatalogo(modulo);
    });
    document.addEventListener?.('visibilitychange', () => {
        if (document.visibilityState === 'visible') return ricaricaCatalogo(modulo);
    });
}

/** Voci del trimestre indicato nel modulo e catalogo delle misure, letti insieme all'avvio. */
async function caricaIniziale(modulo) {
    const { form, catalogo } = modulo;
    try {
        const [categorie, misure] = await Promise.all([
            leggiCategorie(form?.elements?.anno?.value, form?.elements?.trimestre?.value),
            catalogo.leggi().catch(ripiega('Catalogo delle misure non disponibile', () => null))
        ]);
        modulo.categorie = Array.isArray(categorie) ? categorie : [];
        modulo.categorieValide = Array.isArray(categorie);
        return catalogo.aggiorna(misure) ? misure : null;
    } catch (causa) {
        registraErrore('Categorie del trimestre non disponibili', causa);
        modulo.categorie = [];
        modulo.categorieValide = false;
        return null;
    }
}

/**
 * Correzione dei conteggi inviati (#420): il modulo si apre con trimestre e misura bloccati e le voci già inviate
 * precompilate. «Annulla correzione» torna alla consultazione da cui era partita.
 */
class CorrezioneConteggi {
    constructor(modulo) {
        this.modulo = modulo;
        this.avviso = document.getElementById('conteggi-correzione');
        this.titolo = document.getElementById('conteggi-correzione-titolo');
        this.testo = document.getElementById('conteggi-correzione-testo');
        this.attiva = false;
        /** Cresce a ogni apertura e chiusura: una risposta in ritardo riconosce così il modulo da cui è partita. */
        this.sessione = 0;
        document.getElementById('conteggi-correzione-annulla')?.addEventListener('click', () => {
            this.chiudi();
            return this.tornaAllaConsultazione();
        });
    }

    /** Blocca trimestre e misura durante la correzione e cambia il testo del pulsante di salvataggio. */
    bloccaContesto(bloccato) {
        const { form, scelta, submit } = this.modulo;
        for (const controllo of [form.elements.anno, form.elements.trimestre, scelta.select]) {
            if (controllo) controllo.disabled = bloccato;
        }
        if (submit) submit.textContent = bloccato ? 'Salva correzione' : 'Salva conteggi';
        if (this.avviso) this.avviso.hidden = !bloccato;
    }

    /** @param {{anno: number, trimestre: number, misuraId: string, nomeMisura: string, voci: Array<object>}} dati */
    async apri({ anno, trimestre, misuraId, nomeMisura, voci }) {
        const { modulo } = this;
        const { form, scelta } = modulo;
        const sessione = ++this.sessione;
        this.attiva = true;
        form.elements.anno.value = String(anno);
        form.elements.trimestre.value = String(trimestre);
        scelta.imposta(String(misuraId));
        this.bloccaContesto(true);
        if (this.testo) {
            this.testo.textContent = `Stai correggendo i conteggi di «${nomeMisura}» per il ${trimestre}º trimestre `
                + `${anno}. Le voci già inviate non si possono togliere: per azzerarne una indica 0. Puoi aggiungere `
                + 'le voci non ancora dichiarate.';
        }
        const esito = esitoModulo(form);
        if (esito) esito.textContent = '';
        document.getElementById('conteggi-tab-compila')?.click?.();
        await aggiornaCategoriePerPeriodo(modulo);
        if (sessione !== this.sessione) return;
        modulo.voci.replaceChildren();
        for (const voce of voci) aggiungiRigaVoce(modulo, voce);
        this.titolo?.focus?.();
    }

    /** Esce dalla correzione e riporta il modulo vuoto, pronto per un nuovo invio. */
    chiudi() {
        if (!this.attiva) return;
        this.sessione++;
        this.attiva = false;
        this.bloccaContesto(false);
        this.modulo.voci.replaceChildren();
        aggiungiRigaVoce(this.modulo);
    }

    /** Modulo all'avvio di un salvataggio, da confrontare con {@link cambiata} quando arriva la risposta. */
    istantanea() {
        return { attiva: this.attiva, sessione: this.sessione };
    }

    /** Vero se, dopo l'istantanea, la OPT ha annullato la correzione o ne ha aperta un'altra. */
    cambiata(istantanea) {
        return istantanea.sessione !== this.sessione;
    }

    /** Scrive un esito sopra il riepilogo degli invii, senza cambiare scheda. */
    annuncia(messaggio) {
        const esitoLettura = document.getElementById('conteggi-lettura-esito');
        if (esitoLettura) esitoLettura.textContent = messaggio;
    }

    /** Torna agli invii registrati; con un esito, aggiorna prima il riepilogo e poi lo annuncia. */
    async tornaAllaConsultazione(aggiorna = null, messaggio = '') {
        document.getElementById('conteggi-tab-inviati')?.click?.();
        if (aggiorna) await aggiorna();
        if (messaggio) this.annuncia(messaggio);
        document.getElementById('rettifica-conteggi-apri')?.focus?.();
    }
}

/** Modulo della OPT per dichiarare i conteggi di un trimestre, con la consultazione dei conteggi già inviati. */
export async function initInserimentoConteggi() {
    const utenteId = document.body.dataset.utente;
    const form = document.getElementById('conteggi');
    const voci = document.getElementById('voci-conteggi');
    const select = form?.querySelector?.('select[name="misuraId"]') ?? null;
    const modulo = {
        form, voci, catalogo: new CatalogoConteggi('opt'),
        submit: form?.querySelector?.('button[type="submit"]') ?? null,
        categorie: [], categorieValide: false, categorieInCorso: false, progressivoCategorie: 0,
        scelta: null, aggiornaLista: null, correzione: null
    };
    const misureIniziali = await caricaIniziale(modulo);
    const scelta = new SceltaMisura({
        form, select, voci,
        avviso: document.getElementById('conteggi-misura-avviso') ?? null,
        cambioBox: document.getElementById('conteggi-cambio-misura') ?? null,
        cambioTesto: document.getElementById('conteggi-cambio-misura-testo') ?? null
    });
    modulo.scelta = scelta;
    modulo.catalogo.onAggiornato = misure => scelta.aggiorna(misure);
    if (select && select.options.length === 0) {
        if (Array.isArray(misureIniziali)) scelta.aggiorna(misureIniziali);
        else scelta.segnalaErroreCatalogo();
    }
    collegaRiletture(modulo);
    scelta.collega({
        svuota: document.getElementById('conteggi-svuota-bozza') ?? null,
        annulla: document.getElementById('conteggi-annulla-cambio') ?? null
    });
    if (voci) {
        voci.replaceChildren();
        aggiungiRigaVoce(modulo);
    }
    document.getElementById('altra-voce-opt')?.addEventListener('click', () => aggiungiRigaVoce(modulo)?.focus());
    modulo.correzione = new CorrezioneConteggi(modulo);
    modulo.aggiornaLista = collegaConsultazioneOpt(modulo.catalogo, utenteId, dati => modulo.correzione.apri(dati));
    form?.addEventListener('submit', event => {
        event.preventDefault();
        return salvaConteggi(modulo);
    });
}
