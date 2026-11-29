module Generador
using Dates, Random, UUIDs
export generar, PUERTAS, PERSONAS, MODULOS
const PUERTAS = [("P2","DOR","LAB-A"),("P3","LAB-A","LAB-B"),("P4","LAB-B","GEN"),("P5","GEN","RAD"),("P7","GEN","ALM"),("P8","ALM","EXT")]
const PERSONAS = ["JS-01","DV-02","MR-03","LP-04","AK-05","IV-07"]
const MODULOS = ["COM","DOR","LAB-A","LAB-B","GEN","RAD","ALM"]
function generar(tipo=rand(["tarjeta","presencia","temperatura"]))
 d=Dict{String,Any}("id"=>string(uuid4()),"origen"=>"SIMULADA_EN_VIVO","fecha_hora"=>Dates.format(now(UTC),dateformat"yyyy-mm-ddTHH:MM:SS.sss")*"Z","tipo"=>tipo)
 if tipo=="tarjeta"
  p,a,b=rand(PUERTAS); rand(Bool) && ((a,b)=(b,a))
  merge!(d,Dict("tarjeta"=>rand(PERSONAS),"puerta"=>p,"modulo"=>a,"modulo_destino"=>b,"resultado"=>rand(["OK","DENEGADO"])))
 elseif tipo=="presencia"
  merge!(d,Dict("modulo"=>rand(MODULOS),"valor"=>rand(0:6)))
 elseif tipo=="temperatura"
  merge!(d,Dict("modulo"=>rand(MODULOS),"valor"=>round(rand()*12+14;digits=1),"unidad"=>"C"))
 else
  throw(ArgumentError("Tipo desconocido"))
 end
 d
end
end
