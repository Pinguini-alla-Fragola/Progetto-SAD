// Caricato nella testata, prima dei moduli. Il contorno di fuoco serve a chi si sposta con la tastiera: dopo un tocco
// o un clic, anche quando la pagina sposta il fuoco da sola (una finestra che si apre, una sezione mostrata), il
// browser lo disegnerebbe comunque. Qui si ricorda l'ultimo modo usato in data-input sulla radice: «puntatore» dopo un
// tocco o un clic, «tastiera» dopo ogni tasto che non sia la normale scrittura in un campo di testo. Così contano
// anche Invio, Esc, Spazio e le scorciatoie come Alt+freccia giù, che aprono o chiudono un pannello e spostano il
// fuoco. picus.css nasconde il contorno con «puntatore»; senza questo script la pagina lo mostra come sempre.
(() => {
    const radice = document.documentElement;
    const CAMPO_DI_TESTO = 'input:not([type="checkbox"], [type="radio"], [type="button"], [type="submit"], [type="reset"], '
        + '[type="range"]), textarea, select, [contenteditable]:not([contenteditable="false"])';
    const A_CAPO = 'textarea, [contenteditable]:not([contenteditable="false"])';
    // Tasti che da soli non fanno nulla: non dicono ancora come si muoverà chi li preme.
    const MODIFICATORI = new Set(['Shift', 'Control', 'Alt', 'AltGraph', 'Meta', 'CapsLock', 'NumLock', 'Fn', 'Dead',
        'Process', 'Unidentified']);
    // Dentro un campo di testo questi tasti scrivono, cancellano o muovono il cursore, anche con Ctrl o Cmd.
    const MODIFICA_TESTO = new Set(['Backspace', 'Delete', 'ArrowUp', 'ArrowDown', 'ArrowLeft', 'ArrowRight', 'Home',
        'End', 'PageUp', 'PageDown']);

    const imposta = modo => {
        if (radice.dataset.input !== modo) radice.dataset.input = modo;
    };
    const scrittura = evento => {
        const campo = evento.target?.closest?.(CAMPO_DI_TESTO);
        if (!campo) return false;
        const { key } = evento;
        // AltGr (Ctrl+Alt su Windows) e Opzione sul Mac scrivono caratteri come @ o €: con Alt conta come scrittura
        // solo un carattere, mentre Alt+freccia giù e le altre scorciatoie restano comandi.
        if (evento.altKey && key.length !== 1) return false;
        return evento.isComposing || key.length === 1 || MODIFICA_TESTO.has(key)
            || (key === 'Enter' && !evento.ctrlKey && !evento.metaKey && Boolean(campo.matches?.(A_CAPO)));
    };

    imposta('puntatore');
    addEventListener('keydown', evento => {
        if (!MODIFICATORI.has(evento.key) && !scrittura(evento)) imposta('tastiera');
    }, true);
    addEventListener('pointerdown', () => imposta('puntatore'), true);
})();
