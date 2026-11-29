-- | Validaciones que cruzan varias fuentes. Cada una es una función
-- 'Analisis -> Analisis' y se aplican en cadena con composición (.).
module Halley.Validacion
  ( validarCruzado
  , Corte (..)
  , cortesDe
  ) where

import Data.List (find, nub, sortOn)
import Data.Maybe (listToMaybe)
import Halley.Texto (contiene)
import Halley.Tiempo
import Halley.Tipos

validarCruzado :: Analisis -> Analisis
validarCruzado =
    marcarTarjetasPerdidas
  . verificarDeclaracionesEnergia
  . verificarSensoresEnCorte

-- ---------------------------------------------------------------------
-- Cortes de energía (desde energia.json)
-- ---------------------------------------------------------------------

data Corte = Corte
  { coInicio  :: Instante
  , coFin     :: Maybe Instante      -- ^ Nothing = no se registró el regreso
  , coModulos :: [String]
  , coRef     :: Ref
  , coRefFin  :: Maybe Ref
  } deriving (Eq, Show)

-- | Agrupa los eventos CORTE_ENERGIA por registro y les busca el primer
-- ENERGIA_RESTABLECIDA posterior.
cortesDe :: [Evento] -> [Corte]
cortesDe eventos =
  [ Corte inicio (desde . evIntervalo <$> fin) modulos ref (evOrigen <$> fin)
  | ref <- nub [evOrigen e | e <- eventos, evTipo e == CorteEnergia]
  , let delCorte = [e | e <- eventos, evOrigen e == ref]
        inicio = minimum (map (desde . evIntervalo) delCorte)
        modulos = [m | Just m <- map evModulo delCorte]
        fin = listToMaybe (sortOn (desde . evIntervalo)
                [e | e <- eventos, evTipo e == EnergiaRestablecida, desde (evIntervalo e) > inicio])
  ]

-- | ¿Hay un corte activo que afecte al módulo en ese instante?
corteEn :: [Corte] -> String -> Instante -> Maybe Corte
corteEn cortes modulo t =
  find (\c -> modulo `elem` coModulos c && coInicio c <= t && maybe True (t <) (coFin c)) cortes

-- ---------------------------------------------------------------------
-- 1. Lectores de tarjeta y sensores de presencia no registran sin energía
-- ---------------------------------------------------------------------

verificarSensoresEnCorte :: Analisis -> Analisis
verificarSensoresEnCorte an = an { anProblemas = anProblemas an ++ nuevos }
  where
    cortes = cortesDe (anEventos an)
    nuevos =
      [ Problema (evOrigen e) Contradictorio
          (que ++ " registrado a las " ++ formatearHora t ++ " en " ++ m
           ++ ", pero energia.json indica que ese módulo estaba sin energía (los sensores no registran sin energía)")
          (Just (coRef c)) True
      | e <- anEventos an
      , Just que <- [segunTipo (evTipo e)]
      , Just m <- [evModulo e]
      , let t = desde (evIntervalo e)
      , Just c <- [corteEn cortes m t]
      ]
    segunTipo t = case t of
      UsoTarjeta      -> Just "Uso de tarjeta"
      ConteoPresencia -> Just "Conteo de presencia"
      _               -> Nothing

-- ---------------------------------------------------------------------
-- 2. Lo que dicen las personas sobre la luz vs. energia.json
-- ---------------------------------------------------------------------

data Declaracion = SeFue | SinLuz | Volvio
  deriving (Eq, Show)

declaracionEnergia :: String -> Maybe Declaracion
declaracionEnergia t
  | contiene "se fue la luz" t = Just SeFue
  | contiene "volvio la energia" t || contiene "volvio la luz" t = Just Volvio
  | contiene "sin luz" t = Just SinLuz
  | otherwise = Nothing

-- | Módulo nombrado en el texto ("aquí en radio", "en el comedor").
moduloNombrado :: String -> Maybe String
moduloNombrado t = listToMaybe [m | (palabra, m) <- tabla, contiene palabra t]
  where
    tabla = [ ("en radio", "RAD"), ("comedor", "COM"), ("dormitorios", "DOR")
            , ("generadores", "GEN"), ("almacen", "ALM") ]

-- | Tolerancia para "se fue" / "volvió": el aviso puede llegar un poco
-- después del registro del medidor.
toleranciaSegundos :: Integer
toleranciaSegundos = 120

verificarDeclaracionesEnergia :: Analisis -> Analisis
verificarDeclaracionesEnergia an = an { anProblemas = anProblemas an ++ concatMap revisar declaraciones }
  where
    eventos = anEventos an
    cortes = cortesDe eventos
    declaraciones =
      [ (e, d) | e <- eventos, evTipo e `elem` [MensajeRadio, EntradaBitacora]
               , Just d <- [declaracionEnergia (evDetalle e)] ]

    revisar (e, d) = case d of
      SeFue -> cercano "Dice que se fue la luz" [(coInicio c, coRef c) | c <- cortes] "el corte"
      Volvio -> cercano "Dice que volvió la energía"
                  [(fin, ref) | c <- cortes, Just fin <- [coFin c], Just ref <- [coRefFin c]] "el restablecimiento"
      SinLuz -> sinLuz
      where
        iv = evIntervalo e
        hora = formatearHora (desde iv)

        -- ¿Hay un registro del medidor dentro del intervalo (con tolerancia)?
        cercano frase marcas nombre
          | any (\(t, _) -> t >= sumarSegundos (-toleranciaSegundos) (desde iv) && t <= hasta iv) marcas = []
          | otherwise = case reverse (sortOn fst [(t, r) | (t, r) <- marcas, t <= hasta iv]) of
              ((t, r) : _) ->
                [ Problema (evOrigen e) Contradictorio
                    (frase ++ " a las " ++ hora ++ ", pero energia.json registra " ++ nombre ++ " a las "
                     ++ formatearHora t ++ " (" ++ show (minutos t) ++ " min antes). Las horas no coinciden")
                    (Just r) True ]
              [] ->
                [ Problema (evOrigen e) Contradictorio
                    (frase ++ " a las " ++ hora ++ ", pero energia.json no registra " ++ nombre ++ " antes de esa hora")
                    Nothing True ]
        minutos (Instante t) = let Instante a = desde iv in (a - t) `div` 60

        sinLuz = case moduloNombrado (evDetalle e) of
          Just m
            | Just _ <- corteEn cortes m (desde iv) -> []
            | otherwise ->
                [ Problema (evOrigen e) Contradictorio
                    ("Dice que no hay luz en " ++ m ++ " a las " ++ hora ++ ", pero según energia.json "
                     ++ m ++ " no estaba afectado por el corte" ++ notaCorte)
                    (coRef <$> corteActivo) True ]
          Nothing
            | Just _ <- corteActivo -> []
            | otherwise ->
                [ Problema (evOrigen e) Contradictorio
                    ("Dice que no hay luz a las " ++ hora ++ ", pero energia.json no registra un corte activo")
                    Nothing True ]
          where
            corteActivo = find (\c -> coInicio c <= hasta iv && maybe True (desde iv <) (coFin c)) cortes
            notaCorte = maybe "" (const " (el corte de esa hora lo excluye)") corteActivo

-- ---------------------------------------------------------------------
-- 3. Tarjetas usadas después de reportarse perdidas
-- ---------------------------------------------------------------------

marcarTarjetasPerdidas :: Analisis -> Analisis
marcarTarjetasPerdidas an = an { anEventos = map marcar (anEventos an), anProblemas = anProblemas an ++ nuevos }
  where
    reportes = [ (t, desde (evIntervalo e), evOrigen e)
               | e <- anEventos an, evTipo e == TarjetaReportadaPerdida, Just t <- [evTarjeta e] ]
    reporteDe e = find (\(t, cuando, _) -> evTipo e == UsoTarjeta && evTarjeta e == Just t
                                          && desde (evIntervalo e) >= cuando) reportes

    marcar e = case reporteDe e of
      Nothing -> e
      Just _ -> e { evIdentidad = Just Incierta
                  , evDetalle = evDetalle e ++ " (tarjeta reportada como perdida: no se sabe quién la usó)" }

    nuevos =
      [ Problema (evOrigen e) Contradictorio
          ("La tarjeta " ++ t ++ " se usó a las " ++ formatearHora (desde (evIntervalo e))
           ++ ", después de que la bitácora reportara su pérdida. No se puede afirmar que la usó su titular")
          (Just ref) True
      | e <- anEventos an, Just (t, _, ref) <- [reporteDe e] ]
