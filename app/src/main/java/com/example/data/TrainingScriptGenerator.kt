package com.example.data

import com.example.model.TrainingJobType

object TrainingScriptGenerator {

    fun generate(
        name: String,
        jobType: TrainingJobType,
        baseModel: String,
        datasetName: String,
        loraRank: Long,
        learningRate: String,
        epochs: Long,
        batchSize: Long
    ): String = when (jobType) {
        TrainingJobType.RAG_INGESTION -> """
            # Kolistefre AI — RAG Knowledge Ingestion Blueprint (FAISS)
            # Project: $name
            # NOTE: RAG ingestion indexes documents for retrieval. It does NOT modify model weights.
            # Run on your external Python server: pip install faiss-cpu sentence-transformers

            from pathlib import Path
            import json
            import faiss
            from sentence_transformers import SentenceTransformer

            DATASET_PATH = Path("$datasetName")
            INDEX_OUT = Path("artifacts/${name.lowercase().replace(Regex("[^a-z0-9]+"), "_")}.faiss")
            EMBED_MODEL = "BAAI/bge-small-en-v1.5"

            def main():
                model = SentenceTransformer(EMBED_MODEL)
                docs = [line.strip() for line in DATASET_PATH.read_text(encoding="utf-8").splitlines() if line.strip()]
                embeddings = model.encode(docs, normalize_embeddings=True)
                index = faiss.IndexFlatIP(embeddings.shape[1])
                index.add(embeddings.astype("float32"))
                INDEX_OUT.parent.mkdir(parents=True, exist_ok=True)
                faiss.write_index(index, str(INDEX_OUT))
                INDEX_OUT.with_suffix(".json").write_text(json.dumps(docs, indent=2), encoding="utf-8")
                print(f"Indexed {len(docs)} chunks -> {INDEX_OUT}")

            if __name__ == "__main__":
                main()
        """.trimIndent()

        TrainingJobType.QLORA_FINETUNE, TrainingJobType.LORA_FINETUNE -> {
            val useQlora = jobType == TrainingJobType.QLORA_FINETUNE
            val slug = name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "kolistefre_coder" }
            """
            # Kolistefre AI — ${jobType.label} Training Pipeline
            # Run Name: $name
            # IMPORTANT: Execute this script on an external CUDA GPU host.
            # Requirements: pip install torch transformers peft datasets bitsandbytes accelerate trl

            import os
            import torch
            from datasets import load_dataset
            from transformers import AutoModelForCausalLM, AutoTokenizer, BitsAndBytesConfig, TrainingArguments
            from peft import LoraConfig, get_peft_model, prepare_model_for_kbit_training
            from trl import SFTTrainer

            BASE_MODEL = "$baseModel"
            DATASET_PATH = "$datasetName"
            OUTPUT_DIR = "./checkpoints/$slug"

            def main():
                if not torch.cuda.is_available():
                    raise RuntimeError("CUDA GPU required for fine-tuning. Provision an external GPU before running.")

                tokenizer = AutoTokenizer.from_pretrained(BASE_MODEL, trust_remote_code=True)
                if tokenizer.pad_token is None:
                    tokenizer.pad_token = tokenizer.eos_token

                ${if (useQlora) """quant_config = BitsAndBytesConfig(
                    load_in_4bit=True,
                    bnb_4bit_quant_type="nf4",
                    bnb_4bit_use_double_quant=True,
                    bnb_4bit_compute_dtype=torch.bfloat16,
                )
                model = AutoModelForCausalLM.from_pretrained(
                    BASE_MODEL,
                    quantization_config=quant_config,
                    device_map="auto",
                )
                model = prepare_model_for_kbit_training(model)""" else """model = AutoModelForCausalLM.from_pretrained(
                    BASE_MODEL,
                    torch_dtype=torch.bfloat16,
                    device_map="auto",
                )"""}

                lora_config = LoraConfig(
                    r=$loraRank,
                    lora_alpha=${loraRank * 2},
                    lora_dropout=0.05,
                    bias="none",
                    task_type="CAUSAL_LM",
                    target_modules=["q_proj", "k_proj", "v_proj", "o_proj"],
                )
                model = get_peft_model(model, lora_config)
                model.print_trainable_parameters()

                data_file = DATASET_PATH if os.path.exists(DATASET_PATH) else None
                dataset = load_dataset("json", data_files=data_file, split="train") if data_file else load_dataset(DATASET_PATH, split="train")

                training_args = TrainingArguments(
                    output_dir=OUTPUT_DIR,
                    num_train_epochs=$epochs,
                    per_device_train_batch_size=$batchSize,
                    gradient_accumulation_steps=4,
                    learning_rate=$learningRate,
                    logging_steps=10,
                    save_strategy="epoch",
                    bf16=torch.cuda.is_bf16_supported(),
                    optim="${if (useQlora) "paged_adamw_8bit" else "adamw_torch"}",
                    report_to="none",
                )

                trainer = SFTTrainer(
                    model=model,
                    train_dataset=dataset,
                    tokenizer=tokenizer,
                    args=training_args,
                    max_seq_length=2048,
                )
                trainer.train()
                trainer.save_model(OUTPUT_DIR)
                tokenizer.save_pretrained(OUTPUT_DIR)
                print(f"Adapter checkpoint saved to {OUTPUT_DIR}")

            if __name__ == "__main__":
                main()
            """.trimIndent()
        }
    }
}
