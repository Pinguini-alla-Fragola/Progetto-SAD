// Caricato con la barra delle sezioni, solo nell'app (fragments/layout :: barraSchede), prima che la barra si veda.
// Nell'app per iPhone la pagina arriva fino al bordo basso dello schermo, dietro la barretta per tornare alla Home
// (PicusViewController in app/mobile/ios/App/App/CapacitorView.swift lascia il margine solo in alto), ma WebKit non
// lo dice al CSS: env(safe-area-inset-bottom) vale 0. Gli iPhone con la barretta hanno in alto la tacca o la Dynamic
// Island, cioè fra 40 e 70 px tra il bordo alto dello schermo e la pagina; lì, in verticale, la barretta occupa 34 px.
// Se invece WebKit toglie già dalla pagina anche la zona in basso, la differenza supera i 70 px e non serve altro
// margine.
// Il valore va in --app-margine-basso, che scrivania.css usa per tenere la barra sopra la barretta.
(() => {
    if (!/PICUS-App\/\S+ \(iOS\)/.test(navigator.userAgent)) return;
    const BARRETTA_PX = 34;
    const misura = () => {
        const sopra = Math.max(screen.width, screen.height) - innerHeight;
        const verticale = matchMedia('(orientation: portrait)').matches;
        const margine = verticale && sopra >= 40 && sopra < 70 ? BARRETTA_PX : 0;
        document.documentElement.style.setProperty('--app-margine-basso', margine + 'px');
    };
    misura();
    addEventListener('resize', misura);
})();
