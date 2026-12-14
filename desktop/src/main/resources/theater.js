(function(src){
          var fs=[].slice.call(document.querySelectorAll('iframe')), f=null;
          for(var i=0;i<fs.length;i++){ if(fs[i].src===src){ f=fs[i]; break; } }
          if(!f) return 'introuvable';
          f.setAttribute('data-tvtheater','1'); f.setAttribute('allowfullscreen','');
          // arrêter les autres lecteurs (le lecteur par défaut continuait à jouer en fond)
          fs.forEach(function(o){ if(o!==f && o.parentNode){ try{ o.src='about:blank'; }catch(e){} o.parentNode.removeChild(o); } });
          var st=document.createElement('style');
          st.textContent='html,body{overflow:hidden!important;background:#000!important;margin:0!important}'+
            'body *{visibility:hidden!important}'+
            'iframe[data-tvtheater]{visibility:visible!important;position:fixed!important;left:0!important;top:0!important;'+
            'width:100vw!important;height:100vh!important;max-width:none!important;max-height:none!important;'+
            'z-index:2147483647!important;border:0!important;margin:0!important;padding:0!important;background:#000!important;transform:none!important}';
          (document.head||document.documentElement).appendChild(st);
          for(var p=f.parentElement;p&&p!==document.documentElement;p=p.parentElement){
            ['transform','filter','contain','perspective'].forEach(function(k){ p.style.setProperty(k,'none','important'); });
          }
          window.scrollTo(0,0);
          return 'ok';
        })(SRC_ARG)
