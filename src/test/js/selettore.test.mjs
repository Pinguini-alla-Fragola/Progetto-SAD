/**
 * Menu a tendina di PICUS: il <select> resta nel modulo, nascosto, e il campo nuovo ne mostra la scelta; si apre col
 * clic o con la tastiera, salta le voci spente e scrive nel <select> come farebbe l'utente.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { collegaSelettore, collegaSelettori } from '../../main/resources/static/js/selettore.js';
import { ElementoFinto, creaDocumento, creaSelect, registraEventi } from './supporto/documento-componenti.mjs';

const VOCI = [['Scegli', ''], ['Assistente sociale', 'AS'], ['Educatore', 'ED', { disabled: true }], ['Psicologo', 'PS'],
    ['Mediatore', 'ME']];

function prepara(voci = VOCI, opzioni = {}) {
    const documento = creaDocumento(opzioni);
    const select = creaSelect(documento, voci);
    collegaSelettore(select);
    const campo = select.parentElement.querySelector('.sel-campo');
    const elenco = documento.body.querySelector('.sel-elenco');
    const pannello = documento.body.querySelector('.sel-pannello');
    return { documento, select, campo, elenco, pannello, eventi: registraEventi(select) };
}

const voce = (elenco, testo) => elenco.querySelectorAll('[role="option"]').find(nodo => nodo.textContent.startsWith(testo));

test('il <select> resta nel modulo, nascosto, e il campo nuovo ne prende classi, nome e scelta', () => {
    const { select, campo, pannello } = prepara();
    assert.ok(select.classList.contains('sel-originale'));
    assert.equal(select.getAttribute('aria-hidden'), 'true');
    assert.equal(select.tabIndex, -1, 'il Tab salta il <select>');
    assert.equal(select.parentElement.children[1], campo, 'il campo sta subito dopo il <select>');
    assert.equal(campo.getAttribute('role'), 'combobox');
    assert.ok(campo.classList.contains('form-control'), 'stesso aspetto dei campi del modulo');
    assert.equal(campo.getAttribute('aria-label'), 'Tipologia');
    assert.equal(campo.querySelector('.sel-valore').textContent, 'Scegli');
    assert.ok(campo.querySelector('.sel-valore').classList.contains('sel-vuoto'), 'la voce vuota si vede come segnaposto');
    assert.equal(pannello.hidden, true);
});

test('un clic apre l’elenco sulla voce scelta; un clic su una voce la scrive nel <select> e chiude', () => {
    const { select, campo, elenco, pannello, eventi, documento } = prepara();
    campo.clic();
    assert.equal(campo.getAttribute('aria-expanded'), 'true');
    assert.equal(pannello.hidden, false);
    assert.equal(campo.getAttribute('aria-activedescendant'), voce(elenco, 'Scegli').id);

    voce(elenco, 'Psicologo').clic();
    assert.equal(select.value, 'PS');
    assert.deepEqual(eventi, ['input', 'change'], 'il modulo sente la scelta come dall’utente');
    assert.equal(campo.getAttribute('aria-expanded'), 'false');
    assert.equal(pannello.hidden, true);
    assert.equal(campo.querySelector('.sel-valore').textContent, 'Psicologo');
    assert.equal(voce(elenco, 'Psicologo').getAttribute('aria-selected'), 'true');
    assert.equal(documento.activeElement, campo, 'il fuoco torna sul campo');
});

test('col mouse premere su una voce la sceglie: il fuoco resta sul campo e il menu non si chiude prima del clic', async () => {
    const { select, campo, elenco, pannello, documento, eventi } = prepara();
    await campo.premi();
    assert.equal(campo.getAttribute('aria-expanded'), 'true');
    assert.equal(documento.activeElement, campo);

    await voce(elenco, 'Psicologo').premi();
    assert.equal(select.value, 'PS', 'la voce premuta è scelta');
    assert.deepEqual(eventi, ['input', 'change']);
    assert.equal(pannello.hidden, true);
    assert.equal(documento.activeElement, campo, 'il fuoco non è mai uscito dal campo');
});

test('il menu si chiude quando il fuoco lascia il campo, non quando passa al pannello', () => {
    const { campo, elenco } = prepara();
    campo.clic();
    campo.dispatchEvent({ type: 'blur', relatedTarget: elenco });
    assert.equal(campo.getAttribute('aria-expanded'), 'true', 'il fuoco nel pannello tiene aperto il menu');
    campo.dispatchEvent({ type: 'blur', relatedTarget: null });
    assert.equal(campo.getAttribute('aria-expanded'), 'false', 'la finestra lascia il fuoco: il menu si chiude');
});

test('resta nativo anche il <select> che il codice ha già trasformato in campo dei comuni senza data-campo-comune', () => {
    const documento = creaDocumento();
    const conAttributo = creaSelect(documento, VOCI);
    conAttributo.dataset.campoComuneAttivo = 'true';
    const conClasse = creaSelect(documento, VOCI);
    conClasse.classList.add('comune-origine');
    collegaSelettori(documento.body);
    assert.equal(documento.body.querySelectorAll('.sel-campo').length, 0, 'nessun menu sopra il campo con ricerca');
});

test('quando la finestra cambia (un tablet che ruota) il pannello si rimette sotto il campo, anche al fotogramma dopo', () => {
    const { campo, pannello, documento } = prepara();
    campo.clic();
    assert.equal(pannello.style.top, '152px');
    campo.getBoundingClientRect = () => ({ top: 300, bottom: 346, left: 600, right: 880, width: 280, height: 46 });
    const fotogramma = documento.defaultView.cambia('resize');
    assert.equal(pannello.style.top, '352px', 'subito, sul campo già spostato');
    campo.getBoundingClientRect = () => ({ top: 400, bottom: 446, left: 640, right: 920, width: 280, height: 46 });
    fotogramma();
    assert.deepEqual([pannello.style.top, pannello.style.left], ['452px', '640px'], 'al fotogramma dopo, a impaginazione cambiata');
    campo.clic();
    assert.deepEqual(documento.defaultView.ascoltatori.resize, [], 'chiuso il menu, la finestra non lo riposiziona più');
});

test('il pannello sotto il campo non supera l’altezza della finestra; il foglio usa la sua', () => {
    const { campo, pannello, documento } = prepara();
    campo.clic();
    assert.equal(pannello.style.maxHeight, '784px', 'finestra alta 800: 8 px di margine sopra e sotto');
    documento.defaultView.matchMedia = () => ({ matches: true });
    documento.defaultView.cambia('resize');
    assert.equal(pannello.style.maxHeight, undefined, 'come foglio vale il massimo del foglio');
});

test('allargando o stringendo la finestra a menu aperto si passa da foglio a menu sotto il campo, col velo solo dietro al foglio', () => {
    const { campo, pannello, documento } = prepara();
    const velo = documento.body.querySelector('.sel-velo');
    const finestra = documento.defaultView;
    campo.clic();
    assert.equal(velo.hidden, true);
    finestra.matchMedia = () => ({ matches: true });
    finestra.cambia('resize');
    assert.equal(velo.hidden, false, 'diventato foglio: il velo copre la pagina');
    assert.ok(pannello.classList.contains('sel-foglio'));
    assert.equal(pannello.style.top, undefined, 'il foglio non si posiziona sul campo');
    finestra.matchMedia = () => ({ matches: false });
    finestra.cambia('resize');
    assert.equal(velo.hidden, true, 'tornato menu: niente velo');
    assert.equal(pannello.classList.contains('sel-foglio'), false);
    assert.equal(pannello.style.top, '152px', 'di nuovo sotto il campo');
});

test('una voce spenta non si sceglie né col clic né con le frecce', () => {
    const { select, campo, elenco, eventi } = prepara();
    assert.equal(voce(elenco, 'Educatore').getAttribute('aria-disabled'), 'true');
    campo.clic();
    voce(elenco, 'Educatore').clic();
    assert.equal(select.value, '');
    assert.deepEqual(eventi, []);

    campo.tasto('ArrowDown');
    campo.tasto('ArrowDown');
    assert.equal(campo.getAttribute('aria-activedescendant'), voce(elenco, 'Psicologo').id, 'Educatore è saltato');
    campo.tasto('Enter');
    assert.equal(select.value, 'PS');
});

test('tastiera: frecce aprono, Fine va all’ultima, Esc chiude senza cambiare, le lettere saltano alla voce', () => {
    const { select, campo, elenco, eventi } = prepara();
    const apertura = campo.tasto('ArrowDown');
    assert.ok(apertura.defaultPrevented);
    assert.equal(campo.getAttribute('aria-expanded'), 'true');
    campo.tasto('End');
    assert.equal(campo.getAttribute('aria-activedescendant'), voce(elenco, 'Mediatore').id);
    campo.tasto('Escape');
    assert.equal(campo.getAttribute('aria-expanded'), 'false');
    assert.equal(select.value, '', 'Esc non cambia la scelta');

    campo.tasto('p');
    assert.equal(campo.getAttribute('aria-expanded'), 'true', 'una lettera apre l’elenco sulla voce che inizia così');
    assert.equal(campo.getAttribute('aria-activedescendant'), voce(elenco, 'Psicologo').id);
    campo.tasto('Enter');
    assert.equal(select.value, 'PS');
    assert.deepEqual(eventi, ['input', 'change']);
});

test('un valore scritto dal codice nel <select> si vede subito nel campo', () => {
    const { select, campo } = prepara();
    select.value = 'ME';
    assert.equal(campo.querySelector('.sel-valore').textContent, 'Mediatore');
    select.selectedIndex = 1;
    assert.equal(campo.querySelector('.sel-valore').textContent, 'Assistente sociale');
});

test('«selettore:aggiorna» ricostruisce le voci e copia stato spento e validità', () => {
    const { select, campo, elenco } = prepara();
    const nuova = new ElementoFinto('option', select.ownerDocument);
    nuova.textContent = 'Coordinatore';
    nuova.value = 'CO';
    select.append(nuova);
    select.disabled = true;
    select.setAttribute('aria-invalid', 'true');
    select.dispatchEvent(new Event('selettore:aggiorna'));
    assert.ok(voce(elenco, 'Coordinatore'));
    assert.equal(campo.disabled, true);
    assert.equal(campo.getAttribute('aria-invalid'), 'true');
    campo.clic();
    assert.equal(campo.getAttribute('aria-expanded'), 'false', 'spento non si apre');
});

test('i gruppi diventano titoli non sceglibili', () => {
    const documento = creaDocumento();
    const select = creaSelect(documento, [['Scegli', '']]);
    const gruppo = new ElementoFinto('optgroup', documento);
    gruppo.label = 'Area sociale';
    for (const [testo, valore] of [['Assistente sociale', 'AS'], ['Educatore', 'ED']]) {
        const opzione = new ElementoFinto('option', documento);
        opzione.textContent = testo;
        opzione.value = valore;
        gruppo.append(opzione);
    }
    select.append(gruppo);
    collegaSelettore(select);
    const elenco = documento.body.querySelector('.sel-elenco');
    const titolo = elenco.querySelector('.sel-gruppo');
    assert.equal(titolo.textContent, 'Area sociale');
    assert.equal(titolo.getAttribute('role'), 'presentation');
    assert.equal(elenco.querySelectorAll('[role="option"]').length, 3);
});

test('sui telefoni il pannello è un foglio dal basso con il velo', () => {
    const { campo, pannello, documento } = prepara(VOCI, { telefono: true });
    campo.clic();
    assert.ok(pannello.classList.contains('sel-foglio'));
    assert.equal(documento.body.querySelector('.sel-velo').hidden, false);
    assert.equal(pannello.style.top, undefined, 'il foglio non si posiziona sotto il campo');
});

test('restano nativi i <select> con scelte, comuni, scelte multiple o data-nativo; uno già arricchito non si ripete', () => {
    const documento = creaDocumento();
    const esclusi = ['data-scelte', 'data-campo-comune', 'multiple', 'data-nativo'].map(attributo => {
        const select = creaSelect(documento, VOCI);
        select.setAttribute(attributo, '');
        return select;
    });
    const normale = creaSelect(documento, VOCI);
    collegaSelettori(documento.body);
    collegaSelettori(documento.body);
    for (const select of esclusi) assert.equal(select.classList.contains('sel-originale'), false);
    assert.equal(normale.parentElement.querySelectorAll('.sel-campo').length, 1);
    assert.equal(documento.body.querySelectorAll('.sel-campo').length, 1);
});

/** Un clic che risale ai genitori e ricorda se qualcuno ha annullato l'azione predefinita. */
function clicCheRisale(nodo) {
    const evento = { type: 'click', target: nodo, defaultPrevented: false, preventDefault() { this.defaultPrevented = true; }, stopPropagation() {} };
    for (let corrente = nodo; corrente; corrente = corrente.parentElement) corrente.dispatchEvent(evento);
    return evento;
}

/** Un <select> dentro <label><span>Anno</span>…</label>, con labels come nel browser. */
function preparaConEtichetta() {
    const documento = creaDocumento();
    const select = creaSelect(documento, VOCI);
    const etichetta = select.parentElement;
    const testo = new ElementoFinto('span', documento);
    testo.textContent = 'Anno';
    etichetta.prepend(testo);
    etichetta.cloneNode = () => ({ querySelectorAll: () => [], textContent: 'Anno' });
    Object.defineProperty(select, 'labels', { value: [etichetta] });
    collegaSelettore(select);
    return { documento, select, testo, campo: etichetta.querySelector('.sel-campo') };
}

test('il clic sul testo dell’etichetta apre il menu di PICUS e non il <select> nascosto del sistema', () => {
    const { documento, testo, campo } = preparaConEtichetta();
    const evento = clicCheRisale(testo);
    assert.equal(evento.defaultPrevented, true, 'l’etichetta non attiva il <select> nascosto, che aprirebbe il menu nativo');
    assert.equal(documento.activeElement, campo);
    assert.equal(campo.getAttribute('aria-expanded'), 'true');
});

test('il clic sul campo dentro l’etichetta resta al campo: si apre una volta sola', () => {
    const { campo } = preparaConEtichetta();
    const evento = clicCheRisale(campo);
    assert.equal(evento.defaultPrevented, false);
    assert.equal(campo.getAttribute('aria-expanded'), 'true');
});
