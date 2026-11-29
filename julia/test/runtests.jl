using Test
include("../src/Generador.jl"); include("../src/Validador.jl"); include("../src/Almacenamiento.jl"); include("../src/Transmisor.jl")
using .Generador,.Validador,.Almacenamiento,.Transmisor
@testset "C3" begin
 for t in ["tarjeta","presencia","temperatura"]
  @test all(valida(generar(t)) for _ in 1:50)
 end
 d=generar("presencia"); d["valor"]=-1; @test !valida(d)
 d=generar("tarjeta"); d["puerta"]="P99"; @test !valida(d)
 @test generar()["id"] != generar()["id"]
 mktempdir() do dir
  d=generar(); guardar(dir,d)
  @test length(pendientes(dir))==1
  @test !reenviar(dir,"local";transporte=(u,d)->false)
  @test length(pendientes(dir))==1
  @test reenviar(dir,"local";transporte=(u,d)->true)
  @test isempty(pendientes(dir))
  @test isfile(joinpath(dir,"enviadas",d["id"]*".json"))
 end
end
