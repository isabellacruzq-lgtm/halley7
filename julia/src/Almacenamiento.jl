module Almacenamiento
using JSON, UUIDs
export guardar, pendientes, confirmar
function guardar(raiz,d)
 id=string(UUID(d["id"])); dir=joinpath(raiz,"pendientes"); mkpath(dir)
 ruta=joinpath(dir,id*".json"); tmp=ruta*".tmp"
 open(tmp,"w") do io
  JSON.print(io,d); flush(io)
 end
 mv(tmp,ruta;force=true); ruta
end
function pendientes(raiz)
 dir=joinpath(raiz,"pendientes"); mkpath(dir)
 filter(p->endswith(p,".json"),readdir(dir;join=true))
end
function confirmar(raiz,ruta)
 dir=joinpath(raiz,"enviadas"); mkpath(dir)
 mv(ruta,joinpath(dir,basename(ruta));force=true)
end
end
