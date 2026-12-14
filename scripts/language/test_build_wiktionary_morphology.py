import unittest
from build_wiktionary_morphology import rows, tsv

class WiktionaryMorphologyTest(unittest.TestCase):
    def test_part_of_speech_distinct(self):
        records=[{"lang_code":"en","word":"house","pos":pos,"forms":[{"form":"houses","tags":tags}]} for pos,tags in [("noun",["plural"]),("verb",["third-person","singular","present"])]]
        result=list(rows(records,"en"))
        self.assertEqual(len(result),2)
        self.assertIn("POS=noun",result[0][2])
        self.assertIn("plural",result[0][2])
        self.assertIn("POS=verb",result[1][2])
    def test_original_gloss_and_canonical_owner(self):
        forms=[{"form":"parlare","tags":["canonical"]},{"form":"parlo","tags":["first-person","singular"]},{"form":"parlar","tags":["alternative"]}]
        record={"lang_code":"it","word":"parlo","pos":"verb","forms":forms,"senses":[{"tags":["form-of"],"form_of":[{"word":"parlare"}],"glosses":["原始詞形；說明"]}]}
        result=list(tsv([record],"it"))
        self.assertEqual(len(result),1)
        self.assertTrue(result[0].startswith("parlare\tparlo\tPOS=verb;form-of;source-gloss="))
        self.assertIn("原始詞形；說明",result[0])
        self.assertEqual(list(rows([record],"en")),[])
if __name__=="__main__": unittest.main()
