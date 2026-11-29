-- | Archivos de referencia: personal.csv y estacion.csv.
--
-- A diferencia de las fuentes de evidencia, si un archivo de referencia
-- está mal no se puede integrar nada (no sabríamos quién es quién ni qué
-- puertas existen). Por eso aquí un error es fatal ('Either String').
module Halley.Referencia
  ( Persona (..)
  , Puerta (..)
  , Estacion (..)
  , parsearPersonal
  , parsearEstacion
  , modulosDe
  , buscarPersona
  , buscarPuerta
  , puertaConecta
  , tieneAcceso
  ) where

import Data.List (find, nub)
import Halley.Texto (dividir, lineasArchivo, recortar)

data Persona = Persona
  { perTarjeta :: String   -- ^ identificador de la persona, ej. "IV-07"
  , perNombre  :: String
  , perCargo   :: String
  , perAccesos :: [String] -- ^ puertas que su tarjeta puede abrir
  } deriving (Eq, Show)

data Puerta = Puerta
  { ptaCodigo  :: String
  , ptaModulo1 :: String
  , ptaModulo2 :: String
  , ptaLector  :: Bool
  } deriving (Eq, Show)

data Estacion = Estacion
  { estPersonas :: [Persona]
  , estPuertas  :: [Puerta]
  } deriving (Eq, Show)

-- | Lee personal.csv. Cualquier línea mal formada detiene la integración.
parsearPersonal :: String -> Either String [Persona]
parsearPersonal contenido = case filter (not . null . recortar) (lineasArchivo contenido) of
  (cabecera : filas)
    | cabecera == "tarjeta,nombre,cargo,accesos" -> traverse fila (zip [2 :: Int ..] filas)
    | otherwise -> Left ("personal.csv: cabecera inesperada: " ++ cabecera)
  [] -> Left "personal.csv está vacío"
  where
    fila (n, linea) = case map recortar (dividir ',' linea) of
      [t, nom, car, acc] | not (null t) -> Right (Persona t nom car (words acc))
      _ -> Left ("personal.csv línea " ++ show n ++ " mal formada: " ++ linea)

-- | Lee estacion.csv.
parsearEstacion :: String -> Either String [Puerta]
parsearEstacion contenido = case filter (not . null . recortar) (lineasArchivo contenido) of
  (cabecera : filas)
    | cabecera == "puerta,modulo_1,modulo_2,lector_tarjeta" -> traverse fila (zip [2 :: Int ..] filas)
    | otherwise -> Left ("estacion.csv: cabecera inesperada: " ++ cabecera)
  [] -> Left "estacion.csv está vacío"
  where
    fila (n, linea) = case map recortar (dividir ',' linea) of
      [p, m1, m2, "si"] -> Right (Puerta p m1 m2 True)
      [p, m1, m2, "no"] -> Right (Puerta p m1 m2 False)
      _ -> Left ("estacion.csv línea " ++ show n ++ " mal formada: " ++ linea)

-- | Los módulos conocidos salen de las puertas (incluye EXT).
modulosDe :: Estacion -> [String]
modulosDe = nub . concatMap (\p -> [ptaModulo1 p, ptaModulo2 p]) . estPuertas

buscarPersona :: Estacion -> String -> Maybe Persona
buscarPersona est t = find ((== t) . perTarjeta) (estPersonas est)

buscarPuerta :: Estacion -> String -> Maybe Puerta
buscarPuerta est c = find ((== c) . ptaCodigo) (estPuertas est)

-- | ¿La puerta une esos dos módulos (en cualquier sentido)?
puertaConecta :: Puerta -> String -> String -> Bool
puertaConecta p a b =
  (ptaModulo1 p == a && ptaModulo2 p == b) || (ptaModulo1 p == b && ptaModulo2 p == a)

tieneAcceso :: Persona -> String -> Bool
tieneAcceso persona puerta = puerta `elem` perAccesos persona
