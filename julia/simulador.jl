include("src/Generador.jl"); include("src/Validador.jl"); include("src/Almacenamiento.jl"); include("src/Transmisor.jl")
using .Generador, .Validador, .Almacenamiento, .Transmisor
function main()
 intervalo=length(ARGS)>=1 ? parse(Float64,ARGS[1]) : 2.0
 isfinite(intervalo) && intervalo>0 || error("Intervalo debe ser positivo")
 url=length(ARGS)>=2 ? ARGS[2] : "http://127.0.0.1:8080/api/evidencia"
 limite=length(ARGS)>=3 ? parse(Int,ARGS[3]) : 0
 limite>=0 || error("Cantidad invalida")
 raiz=joinpath(@__DIR__,"registros"); n=0
 println("Simulador activo. Ctrl+C para detener.")
 try
  while limite==0 || n<limite
   inicio=time(); d=generar(); valida(d) || error("Lectura invalida")
   guardar(raiz,d); n+=1; println("Generada: ",d["id"]," ",d["tipo"])
   reenviar(raiz,url) || println("Sin confirmacion: se conserva la lectura")
   sleep(max(0,intervalo-(time()-inicio)))
  end
 catch e
  e isa InterruptException || rethrow()
 finally
  println("Pendientes: ",length(pendientes(raiz)))
 end
end
main()
