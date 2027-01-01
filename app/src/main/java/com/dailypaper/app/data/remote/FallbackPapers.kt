package com.dailypaper.app.data.remote

data class FallbackPaper(
    val arxivId: String,
    val title: String,
    val categories: List<String>,
    val approxCitations: Int
)

/**
 * Curated fallback list of well-cited papers.
 * Every arXiv ID and title below was verified against the live arXiv Atom API.
 */
object FallbackPapers {
    val LIST: List<FallbackPaper> = listOf(
        FallbackPaper("1706.03762", "Attention Is All You Need", listOf("cs.CL", "cs.LG"), 100000),
        FallbackPaper("1603.04467", "TensorFlow: Large-Scale Machine Learning on Heterogeneous Distributed Systems", listOf("cs.DC", "cs.LG"), 25000),
        FallbackPaper("1512.03385", "Deep Residual Learning for Image Recognition", listOf("cs.CV"), 150000),
        FallbackPaper("1412.6980", "Adam: A Method for Stochastic Optimization", listOf("cs.LG"), 140000),
        FallbackPaper("1312.6114", "Auto-Encoding Variational Bayes", listOf("stat.ML", "cs.LG"), 35000),
        FallbackPaper("1409.0473", "Neural Machine Translation by Jointly Learning to Align and Translate", listOf("cs.CL", "cs.LG", "stat.ML"), 35000),
        FallbackPaper("1502.03167", "Batch Normalization: Accelerating Deep Network Training by Reducing Internal Covariate Shift", listOf("cs.LG"), 45000),
        FallbackPaper("1609.02907", "Semi-Supervised Classification with Graph Convolutional Networks", listOf("cs.LG", "stat.ML"), 30000),
        FallbackPaper("1810.04805", "BERT: Pre-training of Deep Bidirectional Transformers for Language Understanding", listOf("cs.CL"), 90000),
        FallbackPaper("1905.11946", "EfficientNet: Rethinking Model Scaling for Convolutional Neural Networks", listOf("cs.LG", "cs.CV", "stat.ML"), 18000),
        FallbackPaper("2005.11401", "Retrieval-Augmented Generation for Knowledge-Intensive NLP Tasks", listOf("cs.CL", "cs.LG"), 8000),
        FallbackPaper("2005.14165", "Language Models are Few-Shot Learners", listOf("cs.CL"), 30000),
        FallbackPaper("2010.11929", "An Image is Worth 16x16 Words: Transformers for Image Recognition at Scale", listOf("cs.CV", "cs.AI", "cs.LG"), 35000),
        FallbackPaper("2103.00020", "Learning Transferable Visual Models From Natural Language Supervision", listOf("cs.CV", "cs.LG"), 20000),
        FallbackPaper("2106.09685", "LoRA: Low-Rank Adaptation of Large Language Models", listOf("cs.CL", "cs.AI", "cs.LG"), 8000),
        FallbackPaper("2108.07258", "On the Opportunities and Risks of Foundation Models", listOf("cs.LG", "cs.AI"), 4000),
        FallbackPaper("2201.11903", "Chain-of-Thought Prompting Elicits Reasoning in Large Language Models", listOf("cs.CL", "cs.AI"), 8000),
        FallbackPaper("2203.15556", "Training Compute-Optimal Large Language Models", listOf("cs.CL", "cs.LG"), 4000),
        FallbackPaper("2302.13971", "LLaMA: Open and Efficient Foundation Language Models", listOf("cs.CL"), 10000),
        FallbackPaper("2305.18290", "Direct Preference Optimization: Your Language Model is Secretly a Reward Model", listOf("cs.LG", "cs.AI", "cs.CL"), 3000),
        FallbackPaper("2307.09288", "Llama 2: Open Foundation and Fine-Tuned Chat Models", listOf("cs.CL", "cs.AI"), 9000),
        FallbackPaper("2401.04088", "Mixtral of Experts", listOf("cs.LG", "cs.CL"), 2000)
    )
}
