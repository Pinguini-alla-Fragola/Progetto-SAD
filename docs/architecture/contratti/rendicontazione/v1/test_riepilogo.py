"""Esempi wire che un consumatore del riepilogo v1 deve poter leggere."""

import tempfile
import unittest
from pathlib import Path

from google.protobuf import descriptor_pb2, descriptor_pool, message_factory
from grpc_tools import protoc


class ContrattoRiepilogoTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        proto = Path(__file__).with_name("riepilogo.proto").resolve()
        with tempfile.TemporaryDirectory() as output:
            descriptor = Path(output) / "riepilogo.pb"
            result = protoc.main([
                "protoc", f"-I{proto.parent}", f"--descriptor_set_out={descriptor}", str(proto)
            ])
            if result:
                raise RuntimeError(f"Compilazione del contratto fallita (protoc {result})")
            schema = descriptor_pb2.FileDescriptorSet.FromString(descriptor.read_bytes())

        pool = descriptor_pool.DescriptorPool()
        pool.Add(schema.file[0])
        service = pool.FindServiceByName("picus.rendicontazione.v1.Rendicontazione")
        cls.method = service.methods_by_name["ConsultaRiepilogoTrimestre"]
        cls.request = message_factory.GetMessageClass(cls.method.input_type)
        cls.response = message_factory.GetMessageClass(cls.method.output_type)

    def test_richiesta_periodo(self):
        self.assertFalse(self.method.client_streaming)
        self.assertFalse(self.method.server_streaming)
        self.assertEqual(self.request.DESCRIPTOR.name, "ConsultaRiepilogoTrimestreRequest")
        self.assertEqual(self.response.DESCRIPTOR.name, "ConsultaRiepilogoTrimestreResponse")
        # Anno 2026 (campo 1) e trimestre 3 (campo 2) nel formato v1.
        self.assertEqual(self.request(anno=2026, trimestre=3).SerializeToString(),
                         bytes.fromhex("08 ea 0f 10 03"))
        for field in ("anno", "trimestre"):
            self.assertFalse(self.request().HasField(field))
            self.assertTrue(self.request(**{field: 0}).HasField(field))

    def test_trimestre_vuoto(self):
        risposta = self.response.FromString(b"")
        self.assertEqual(risposta.numero_schede, 0)
        self.assertEqual(dict(risposta.conteggi), {})

    def test_totali_dichiarati(self):
        # Messaggio v1 fisso. Un produttore e un consumatore rigenerati dallo
        # stesso schema potrebbero altrimenti concordare anche dopo una rottura.
        wire = (b"\x08\x02"
                b"\x12\x0c\x0a\x07anziani\x12\x010"
                b"\x12\x19\x0a\x05donne\x12\x109007199254740993")
        risposta = self.response.FromString(wire)
        self.assertEqual(risposta.numero_schede, 2)
        self.assertEqual(dict(risposta.conteggi), {"anziani": "0", "donne": "9007199254740993"})


if __name__ == "__main__":
    unittest.main()
