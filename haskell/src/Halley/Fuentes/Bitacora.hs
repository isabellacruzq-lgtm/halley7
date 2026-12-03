-- | bitacora.txt: entradas manuscritas "dd/mm - Día N[, HH:MM[ aprox.]]. texto"
module Halley.Fuentes.Bitacora
  ( esInicioBitacora
  , analizarBitacora
  , consistenciaDias
  ) where

import Data.Char (isDigit)
import Data.List (isPrefixOf, sortOn, group, sort)
import Halley.Identidad
import Halley.Referencia
import Halley.Texto (contiene, leerNatural, recortar)
import Halley.Tiempo
import Halley.Tipos

-- | Una entrada ya interpretada.
data Entrada = Entrada
  { enFecha     :: Fecha
  , enDia       :: Maybe Int
  , enIntervalo :: Intervalo
  , enTexto     :: String
  }

-- | Una entrada empieza con "dd/mm".
esInicioBitacora :: String -> Bool
esInicioBitacora l = case l of
  (a : b : '/' : c : d : _) -> all isDigit [a, b, c, d]
  _ -> False

-- | Interpreta una entrada. La bitácora no trae año: se toma el del caso.
leerEntrada :: Contexto -> String -> Maybe Entrada
leerEntrada ctx crudo = do
  let (fechaTxt, resto0) = splitAt 5 (map (\c -> if c == '\n' then ' ' else c) crudo)
  (d, m) <- parsearDiaMes fechaTxt
  let fecha = Fecha (fAnio (ctxFecha ctx)) m d
  if not (fechaValida fecha) then Nothing else do
    resto1 <- quitarPrefijo " - " resto0
    -- "Día N" termina en ',' (sigue la hora) o en '.' (sigue el texto)
    let (diaTxt, resto2) = break (`elem` ",.") resto1
        dia = leerNatural (filter isDigit diaTxt) >>= Just . fromInteger
    case resto2 of
      ',' : conHora -> do
        let horaTxt = take 5 (recortar conHora)
            despues = drop 5 (recortar conHora)
        (h, mi) <- parsearHora ':' horaTxt
        let esAprox = contiene "aprox" (take 8 despues)
            texto = recortar (dropWhile (== '.') (recortar (if esAprox then quitarAprox despues else despues)))
            intervalo = if esAprox then intervaloAproximado fecha h mi else intervaloMinuto fecha h mi
        Just (Entrada fecha dia intervalo texto)
      '.' : texto -> Just (Entrada fecha dia (intervaloDia fecha) (recortar texto))
      _ -> Nothing
  where
    quitarPrefijo p s = if p `isPrefixOf` s then Just (drop (length p) s) else Nothing
    quitarAprox s = drop 1 (dropWhile (/= '.') s)   -- " aprox. Sin luz" -> " Sin luz"

analizarBitacora :: Contexto -> Registro -> Analisis
analizarBitacora ctx reg = case leerEntrada ctx (regCrudo reg) of
  Nothing -> soloProblemas [problema reg Corrupto "La entrada no tiene la forma 'dd/mm - Día N[, HH:MM]. texto'"]
  Just e ->
    let base = (eventoBase reg EntradaBitacora (enIntervalo e))
          { evPersona = perTarjeta <$> autor
          , evIdentidad = Confirmada <$ autor
          , evDetalle = enTexto e
          , evMenciona = mencionadosSinAutor (enTexto e)
          }
        aprox = [ Problema (refDe reg) FormatoHora
                    "Hora aproximada ('aprox.'): se usa un intervalo de ±5 minutos" Nothing True
                | precision (enIntervalo e) == Aproximada ]
    in Analisis (base : tarjetasPerdidas e) aprox [] []
  where
    personas = estPersonas (ctxEstacion ctx)
    -- La bitácora la escribe el jefe de estación (enunciado del caso)
    autor = personaPorCargo personas "jefe"
    mencionadosSinAutor t = filter (\x -> Just x /= fmap perTarjeta autor) (mencionados personas t)

    -- "Petrov dice que perdió su tarjeta": evento derivado para cada
    -- persona nombrada en esa entrada.
    tarjetasPerdidas e
      | contiene "perdio su tarjeta" (enTexto e) =
          [ (eventoBase reg TarjetaReportadaPerdida (enIntervalo e))
              { evPersona = Just t, evIdentidad = Just Confirmada, evTarjeta = Just t
              , evDetalle = "Según la bitácora, " ++ t ++ " reportó la pérdida de su tarjeta" }
          | t <- mencionadosSinAutor (enTexto e) ]
      | otherwise = []

-- | Revisa que "Día N" avance igual que la fecha en todas las entradas
-- (Día 4 = 12/06, Día 5 = 13/06...). La diferencia más común se toma como
-- la correcta y las demás entradas se marcan como contradictorias.
consistenciaDias :: Contexto -> [Registro] -> [Problema]
consistenciaDias ctx regs =
  [ Problema (refDe r) Contradictorio
      ("'Día " ++ show d ++ "' no corresponde con la fecha " ++ take 5 (regCrudo r)
       ++ " según el resto de la bitácora") Nothing True
  | (r, Just e) <- leidas, Just d <- [enDia e], Just base <- [masComun], desfase e d /= base ]
  where
    leidas = [(r, leerEntrada ctx (regCrudo r)) | r <- regs]
    desfase e d = diaDelAnio (enFecha e) - toInteger d
    desfases = [desfase e d | (_, Just e) <- leidas, Just d <- [enDia e]]
    masComun = case sortOn (negate . length) (group (sort desfases)) of
      ((x : _) : _) -> Just x
      _ -> Nothing
    diaDelAnio f = let Instante s = instanteDe f 0 0 0 in s `div` 86400
