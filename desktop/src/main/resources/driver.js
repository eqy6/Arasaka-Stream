(function(ep, pl, plFirst){
          function norm(t){ return (t||'').replace(/\s+/g,' ').trim(); }
          function find(c){
            if(!c) return null;
            // le sélecteur fait foi : le site renomme les boutons après chargement ("Lecteur HD" → "uqload")
            var e=null; try{ if(c.sel) e=document.querySelector(c.sel); }catch(x){}
            if(e && e.tagName.toLowerCase()!==String(c.tag).toLowerCase()) e=null;
            if(!e){ var all=[].filter.call(document.getElementsByTagName(c.tag), function(n){ return norm(n.textContent)===c.text; });
                    e=all[c.ord]||all[0]||null; }
            return e;
          }
          // VRAI appui écran (natif) : le site refuse les clics simulés en JS (lien « expiré »).
          // Avant d'appuyer, on vérifie que c'est bien ce bouton qui est sous le doigt
          // (pubs ou images qui finissent de charger peuvent décaler la page → mauvais lecteur).
          function click(e, tries){ if(!e) return; tries=tries||0;
            try{ e.scrollIntoView({block:'center'}); }catch(x){}
            setTimeout(function(){
              var r=e.getBoundingClientRect();
              if(!(r.width>0 && r.height>0)){ e.click(); return; }
              var x=r.left+r.width/2, y=r.top+r.height/2, hit=document.elementFromPoint(x,y);
              if(hit && hit!==e && !e.contains(hit) && !hit.contains(e) && tries<4){ setTimeout(function(){ click(e, tries+1); }, 500); return; }
              TvBridge.tapCss(x, y, window.innerWidth);
            }, 350); }
          function frameSrc(){ var best=null, ba=-1;
            [].forEach.call(document.querySelectorAll('iframe'), function(f){
              var s=f.getAttribute('src')||''; if(!/^(https?:)?\/\//.test(s)) return;
              var hint=(f.id+' '+f.name+' '+f.className+' '+(f.parentElement?f.parentElement.className:'')).toLowerCase();
              var player=f.hasAttribute('allowfullscreen') || /player|video|embed|host|frame/.test(hint);
              if(!player) return;
              var r=f.getBoundingClientRect(), a=r.width*r.height + (/player/.test(hint)?1e7:0); if(a>ba){ ba=a; best=f.src; } });
            return best; }
          // 1) laisser la page charger son lecteur par défaut AVANT de choisir le nôtre : sinon, sur une connexion
          //    lente, il arrive après notre clic et on le prend pour celui choisi (→ toujours le Lecteur 1)
          setTimeout(function(){
            var beforeEp=frameSrc();
            if(ep) click(find(ep));
            var w=0, prev=null, st=0;
            var wait=setInterval(function(){
              var s=frameSrc(); w++;
              if(s===prev) st++; else { st=0; prev=s; }
              var ready = s && st>=2 && (!ep || s!==beforeEp || w>14);
              if(ready || w>24){ clearInterval(wait); choose(s); }
            }, 300);
            function choose(before){
              // le lecteur demandé est celui que la page a déjà chargé : ne pas recliquer (ça peut invalider le lien)
              var skip = plFirst && before && (!ep || before!==beforeEp);
              if(pl && !skip) click(find(pl));
              // 2) attendre un changement APRÈS notre clic, puis que l'URL soit stable 1,2 s
              var n=0, last=null, stable=0, changed=false;
              var iv=setInterval(function(){
                var s=frameSrc(); n++;
                if(s && s!==before) changed=true;
                if(s===last) stable++; else { stable=0; last=s; }
                var ok = s && stable>=4 && (changed || !pl || skip || n>40);
                if(ok){ clearInterval(iv); TvBridge.onPlayerUrl(s); }
                else if(n>55){ clearInterval(iv); TvBridge.onPlayerUrl(s||''); }
              }, 300);
            }
          }, 1500);
        })(EP_ARG, PL_ARG, PLFIRST_ARG);
