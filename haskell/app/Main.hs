-- | Punto de entrada del componente C1 (integración de evidencia).
--
-- Este es el ÚNICO lugar con IO: lee los ocho archivos, llama a la
-- función pura 'integrar' y escribe el JSON. Java lo ejecuta así
-- (desde la carpeta haskell/):
--
--   runghc -isrc app/Main.hs --datos ../datos
--
-- Opcional: --vivo ARCHIVO.jsonl agrega las lecturas en vivo del simulador
-- (una lectura JSON por línea). Si el archivo no existe, se ignora.
--
-- El JSON sale por la salida estándar (o a un archivo con --salida).
-- Código de salida: 0 = bien, 1 = error en los datos, 2 = error de uso.
module Main (main) where

import Control.Exception (IOException, try)
import Halley.Integracion
import Halley.Json (Json, codificar)
import Halley.Salida
import System.Directory (doesFileExist)
import System.Environment (getArgs)
import System.Exit (ExitCode (..), exitWith)
import System.FilePath ((</>))
import System.IO

data Opciones = Opciones
  { opDatos  :: FilePath
  , opSalida :: Maybe FilePath
  , opVivo   :: Maybe FilePath
  }

leerOpciones :: [String] -> Either String Opciones
leerOpciones = ir (Opciones "../datos" Nothing Nothing)
  where
    ir op [] = Right op
    ir op ("--datos" : d : r) = ir op { opDatos = d } r
    ir op ("--salida" : s : r) = ir op { opSalida = Just s } r
    ir op ("--vivo" : v : r) = ir op { opVivo = Just v } r
    ir _ (x : _) = Left ("Argumento no reconocido: " ++ x ++ ". Uso: --datos CARPETA [--salida ARCHIVO] [--vivo ARCHIVO]")

main :: IO ()
main = do
  hSetEncoding stdout utf8
  hSetEncoding stderr utf8
  args <- getArgs
  case leerOpciones args of
    Left err -> terminar Nothing (errorAJson err) (ExitFailure 2)
    Right op -> do
      lectura <- try (leerArchivos (opDatos op) (opVivo op)) :: IO (Either IOException Archivos)
      case lectura of
        Left e -> terminar (opSalida op) (errorAJson ("No se pudo leer un archivo: " ++ show e)) (ExitFailure 1)
        Right archivos -> case integrar archivos of
          Left err -> terminar (opSalida op) (errorAJson err) (ExitFailure 1)
          Right res -> terminar (opSalida op) (resultadoAJson res) ExitSuccess

leerArchivos :: FilePath -> Maybe FilePath -> IO Archivos
leerArchivos dir vivo =
  Archivos
    <$> leer "personal.csv"
    <*> leer "estacion.csv"
    <*> leer "tarjetas.csv"
    <*> leer "radio.txt"
    <*> leer "energia.json"
    <*> leer "presencia.csv"
    <*> leer "temperatura.csv"
    <*> leer "bitacora.txt"
    <*> maybe (pure "") leerSiExiste vivo
  where
    leer nombre = leerUtf8 (dir </> nombre)

-- | Las lecturas en vivo son opcionales: si el archivo todavía no existe, no hay lecturas.
leerSiExiste :: FilePath -> IO String
leerSiExiste ruta = do
  existe <- doesFileExist ruta
  if existe then leerUtf8 ruta else pure ""

-- | Lee un archivo completo como UTF-8 (en Windows la codificación por
-- defecto no siempre es UTF-8 y las tildes saldrían mal).
leerUtf8 :: FilePath -> IO String
leerUtf8 ruta = withFile ruta ReadMode $ \h -> do
  hSetEncoding h utf8
  contenido <- hGetContents h
  length contenido `seq` return contenido

terminar :: Maybe FilePath -> Json -> ExitCode -> IO ()
terminar destino json codigo = do
  let texto = codificar json ++ "\n"
  case destino of
    Nothing -> putStr texto
    Just ruta -> withFile ruta WriteMode $ \h -> hSetEncoding h utf8 >> hPutStr h texto
  hFlush stdout
  exitWith codigo
