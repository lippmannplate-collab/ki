# LOW ISO 1.0.0
Offline Android kalkulačka pro nízkocitlivé fotografické materiály. Android 6+.
Výpočet: t = t1 × ISO1/ISO2 × (N2/N1)^2 × 2^EV × (výtah/ohnisko)^2.
Volitelná empirická korekce reciprocity: t_corr = t_ref × (t/t_ref)^p pro t > t_ref. Hodnoty p a t_ref jsou uživatelské, nikoli odvozené z ISO. Bez korekce nastavte p=1. Časovač je určen pro otevřenou aplikaci, bez záruky upozornění na pozadí. Profily i poslední hodnoty jsou lokální.
GitHub Actions sestaví debug APK. Pro stabilní aktualizace je potřeba trvalý podpisový klíč; automatický debug podpis není distribuční podpis.

## 1.1.0 — fotoaparát jako expozimetr
Zadní fotoaparát přes Camera2: odrazové měření z automatické expozice, EV100 = log2(N²/t × 100/ISO). Výsledná kalibrace je aditivní posun EV uložený pro konkrétní ID fotoaparátu. Při nedostupných expozičních metadatech nelze měřit; režim ručního kalkulátoru zůstává funkční. Nejde o luxmetr ani certifikovaný bodový expozimetr. Přesnost ověřte referenčním expozimetrem za stejného osvětlení; pozor na krajní rozsah telefonu, protisvětlo a spektrální citlivost filmu. Náhled se neukládá. Debug podpis může být jiný než v 1.0.0.

## 1.2.0
ISO filmu/EI a pracovní clona jsou trvale nahoře v živém expozimetru; výsledný čas se přepočítává za chodu včetně dříve nastavených korekcí. Tlačítko Použít přenese měření i obě hodnoty do kalkulátoru. ISO snímače je oddělený údaj.

## 1.2.1
Automatické ISO a clona snímače telefonu nejsou zobrazovány. Slouží pouze k internímu odvození EV100. Zobrazené ISO a clona v živém expozimetru jsou hodnoty zadané uživatelem pro filmový fotoaparát; automatika je nemění.
