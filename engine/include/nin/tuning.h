// Numbers that weigh the scores, as in Nintype. The names and addresses say where it uses them.
#pragma once
#include "nin/curve.h"

namespace nin::tuning {

// Emkey::convertMarkovScoreToMultiplier (0x6cba44)
inline constexpr CurvePoint convertMarkovScoreToMultiplier_points[] = {{20.0f, 1.0f}, {50.0f, 1.1f}, {500.0f, 1.3f}, {2000.0f, 1.5f}, {6000.0f, 1.6f}, {10000.0f, 1.7f}, {100000.0f, 1.8f}};
inline constexpr Curve convertMarkovScoreToMultiplier{convertMarkovScoreToMultiplier_points};

// Emkey::calculate_backtouchtravel_mult (0x7d9af8)
inline constexpr CurvePoint calculate_backtouchtravel_mult_points[] = {{0.0f, 1.0f}, {0.02f, 0.8f}, {0.04f, 0.6f}, {0.1f, 0.4f}, {0.2f, 0.3f}, {0.5f, 0.1f}, {1.0f, 0.05f}, {2.0f, 0.01f}, {4.0f, 0.004f}};
inline constexpr Curve calculate_backtouchtravel_mult{calculate_backtouchtravel_mult_points};

// Emkey::calculate_backtravel_mult (0x7d9ccc)
inline constexpr CurvePoint calculate_backtravel_mult_points[] = {{0.0f, 1.0f}, {0.02f, 0.98f}, {0.04f, 0.93f}, {0.1f, 0.5f}, {0.2f, 0.3f}, {0.5f, 0.1f}, {1.0f, 0.05f}, {2.0f, 0.01f}, {4.0f, 0.004f}};
inline constexpr Curve calculate_backtravel_mult{calculate_backtravel_mult_points};

// Emkey::calculate_strict_backtravel_mult (0x7d9ecc)
inline constexpr CurvePoint calculate_strict_backtravel_mult_points[] = {{0.0f, 1.0f}, {0.02f, 0.96f}, {0.04f, 0.93f}, {0.1f, 0.91f}, {0.2f, 0.89f}, {0.5f, 0.86f}, {1.0f, 0.83f}, {2.0f, 0.8f}, {4.0f, 0.75f}};
inline constexpr Curve calculate_strict_backtravel_mult{calculate_strict_backtravel_mult_points};

// Emkey::mootouchlist_getExplicitResult (0x948764)
inline constexpr CurvePoint mootouchlist_getExplicitResult_points[] = {{-0.1f, 0.0f}, {0.0f, 0.15f}, {0.1f, 0.2f}, {0.3f, 0.7f}, {0.5f, 1.0f}};
inline constexpr Curve mootouchlist_getExplicitResult{mootouchlist_getExplicitResult_points};

// Emkey::calculate_coverage_score (0x94c6f8)
inline constexpr CurvePoint calculate_coverage_score_points[] = {{0.25f, 1.0f}, {0.5f, 0.8f}, {0.75f, 0.4f}, {1.0f, 0.25f}, {1.5f, 0.0f}};
inline constexpr Curve calculate_coverage_score{calculate_coverage_score_points};

// Emkey::ACCollectage::collect (0x105de40)
inline constexpr CurvePoint ACCollectage_collect_points[] = {{0.0f, 1.0f}, {3600.0f, 0.9f}, {86400.0f, 0.8f}, {2592000.0f, 0.5f}};
inline constexpr Curve ACCollectage_collect{ACCollectage_collect_points};

// Emkey::AutospaceModule::calculateTimingReductionBetweenTouches (0xed5ed4)
inline constexpr CurvePoint AutospaceModule_calculateTimingReductionBetweenTouches_points[] = {{0.3f, 0.05f}, {0.7f, 0.023f}, {1.2f, 0.01f}, {1.5f, 0.0f}};
inline constexpr Curve AutospaceModule_calculateTimingReductionBetweenTouches{AutospaceModule_calculateTimingReductionBetweenTouches_points};

// Emkey::AutospaceModule::syncAutospaceStatsPostSearch (0xed835c)
inline constexpr CurvePoint AutospaceModule_syncAutospaceStatsPostSearch_0_points[] = {{0.5f, 0.1f}, {0.6f, 0.2f}, {0.7f, 0.5f}, {0.8f, 0.78f}, {0.9f, 0.94f}, {1.0f, 1.1f}};
inline constexpr Curve AutospaceModule_syncAutospaceStatsPostSearch_0{AutospaceModule_syncAutospaceStatsPostSearch_0_points};

// Emkey::AutospaceModule::syncAutospaceStatsPostSearch (0xed835c)
inline constexpr CurvePoint AutospaceModule_syncAutospaceStatsPostSearch_1_points[] = {{0.5f, 0.1f}, {0.6f, 0.3f}, {0.7f, 0.7f}, {0.8f, 0.9f}, {0.9f, 1.0f}, {1.0f, 1.25f}};
inline constexpr Curve AutospaceModule_syncAutospaceStatsPostSearch_1{AutospaceModule_syncAutospaceStatsPostSearch_1_points};

// Emkey::LangEnv::langflow_onWordUsage (0x4a164c)
inline constexpr CurvePoint LangEnv_langflow_onWordUsage_points[] = {{0.0f, 1.0f}, {0.3f, 0.6f}, {0.7f, 0.55f}, {1.0f, 0.45f}};
inline constexpr Curve LangEnv_langflow_onWordUsage{LangEnv_langflow_onWordUsage_points};

// Emkey::LangEnv::getBuiltinChainValue (0x4a8880)
inline constexpr CurvePoint LangEnv_getBuiltinChainValue_points[] = {{4.0f, 1.0f}, {10.0f, 0.0f}};
inline constexpr Curve LangEnv_getBuiltinChainValue{LangEnv_getBuiltinChainValue_points};

// Emkey::MarkovDom::calcScoreMult (0x827864)
inline constexpr CurvePoint MarkovDom_calcScoreMult_points[] = {{0.0f, 0.0f}, {1.0f, 1.0f}, {2.0f, 0.8f}, {3.0f, 0.6f}, {4.0f, 0.4f}, {5.0f, 0.2f}, {6.0f, 0.1f}};
inline constexpr Curve MarkovDom_calcScoreMult{MarkovDom_calcScoreMult_points};

// Emkey::MooTouchPoint::syncFuturePlanarCoverage (0x94dddc)
inline constexpr CurvePoint MooTouchPoint_syncFuturePlanarCoverage_0_points[] = {{3.0f, 1.0f}, {3.7f, 0.6f}, {4.5f, 0.0f}};
inline constexpr Curve MooTouchPoint_syncFuturePlanarCoverage_0{MooTouchPoint_syncFuturePlanarCoverage_0_points};

// Emkey::MooTouchPoint::syncFuturePlanarCoverage (0x94dddc)
inline constexpr CurvePoint MooTouchPoint_syncFuturePlanarCoverage_1_points[] = {{2.0f, 1.0f}, {2.7f, 0.6f}, {3.5f, 0.0f}};
inline constexpr Curve MooTouchPoint_syncFuturePlanarCoverage_1{MooTouchPoint_syncFuturePlanarCoverage_1_points};

// Emkey::MooTouchPoint::syncFuturePlanarCoverage (0x94dddc)
inline constexpr CurvePoint MooTouchPoint_syncFuturePlanarCoverage_2_points[] = {{1.0f, 1.0f}, {1.5f, 0.6f}, {2.3f, 0.0f}};
inline constexpr Curve MooTouchPoint_syncFuturePlanarCoverage_2{MooTouchPoint_syncFuturePlanarCoverage_2_points};

// Emkey::MooTouchPoint::novisitMultpen (0x950c44)
inline constexpr CurvePoint MooTouchPoint_novisitMultpen_points[] = {{0.0f, 1.0f}, {15.0f, 0.99f}, {30.0f, 0.95f}, {45.0f, 0.9f}, {90.0f, 0.6f}, {130.0f, 0.3f}};
inline constexpr Curve MooTouchPoint_novisitMultpen{MooTouchPoint_novisitMultpen_points};

// Emkey::MooTouchPoint::considerSlideVSHist (0x9512fc)
inline constexpr CurvePoint MooTouchPoint_considerSlideVSHist_0_points[] = {{0.2f, 1.0f}, {0.3f, 0.9f}, {0.5f, 0.7f}, {1.0f, 0.4f}, {1.5f, 0.0f}};
inline constexpr Curve MooTouchPoint_considerSlideVSHist_0{MooTouchPoint_considerSlideVSHist_0_points};

// Emkey::MooTouchPoint::considerSlideVSHist (0x9512fc)
inline constexpr CurvePoint MooTouchPoint_considerSlideVSHist_1_points[] = {{2.0f, 1.0f}, {3.0f, 0.7f}, {5.0f, 0.5f}};
inline constexpr Curve MooTouchPoint_considerSlideVSHist_1{MooTouchPoint_considerSlideVSHist_1_points};

// Emkey::Moopad::performKeyboardQuickSwitch (0x672730)
inline constexpr CurvePoint Moopad_performKeyboardQuickSwitch_points[] = {{320.0f, 50.0f}, {600.0f, 200.0f}, {768.0f, 300.0f}, {1024.0f, 480.0f}};
inline constexpr Curve Moopad_performKeyboardQuickSwitch{Moopad_performKeyboardQuickSwitch_points};

// Emkey::Moopad::addTraversal (0x673d38)
inline constexpr CurvePoint Moopad_addTraversal_0_points[] = {{0.5f, 1.0f}, {0.7f, 0.95f}, {1.0f, 0.9f}, {1.5f, 0.8f}, {2.0f, 0.7f}, {3.0f, 0.65f}};
inline constexpr Curve Moopad_addTraversal_0{Moopad_addTraversal_0_points};

// Emkey::Moopad::addTraversal (0x673d38)
inline constexpr CurvePoint Moopad_addTraversal_1_points[] = {{0.0f, 1.0f}, {0.1f, 1.15f}, {0.2f, 1.3f}, {0.33f, 1.9f}, {0.5f, 3.0f}};
inline constexpr Curve Moopad_addTraversal_1{Moopad_addTraversal_1_points};

// Emkey::Moopad::maybeRetireSlidingMootouch (0x6823a8)
inline constexpr CurvePoint Moopad_maybeRetireSlidingMootouch_points[] = {{0.66f, 0.2f}, {0.7f, 0.3f}, {1.0f, 0.4f}, {1.2f, 0.5f}};
inline constexpr Curve Moopad_maybeRetireSlidingMootouch{Moopad_maybeRetireSlidingMootouch_points};

// Emkey::Moopad::syncPredictedText (0x6c4670)
inline constexpr CurvePoint Moopad_syncPredictedText_0_points[] = {{30.0f, 1.5f}, {40.0f, 1.0f}, {50.0f, 0.7f}, {80.0f, 0.4f}, {100.0f, 0.2f}, {120.0f, 0.2f}};
inline constexpr Curve Moopad_syncPredictedText_0{Moopad_syncPredictedText_0_points};

// Emkey::Moopad::syncPredictedText (0x6c4670)
inline constexpr CurvePoint Moopad_syncPredictedText_1_points[] = {{1.0f, 0.0f}, {2.0f, 0.0f}, {3.0f, 0.1f}, {4.0f, 0.2f}, {5.0f, 0.3f}, {7.0f, 0.5f}, {10.0f, 1.0f}};
inline constexpr Curve Moopad_syncPredictedText_1{Moopad_syncPredictedText_1_points};

// Emkey::Moopad::syncPredictedText (0x6c4670)
inline constexpr CurvePoint Moopad_syncPredictedText_2_points[] = {{0.0f, 1.0f}, {0.5f, 0.7f}, {1.0f, 0.5f}, {2.0f, 0.1f}, {3.0f, 0.0f}};
inline constexpr Curve Moopad_syncPredictedText_2{Moopad_syncPredictedText_2_points};

// Emkey::Moopad::syncBackspaceRetypePenalties (0x6cc0b8)
inline constexpr CurvePoint Moopad_syncBackspaceRetypePenalties_points[] = {{0.2f, 0.95f}, {0.4f, 0.6f}, {0.7f, 0.5f}, {1.2f, 0.7f}, {1.8f, 0.85f}, {2.5f, 1.0f}};
inline constexpr Curve Moopad_syncBackspaceRetypePenalties{Moopad_syncBackspaceRetypePenalties_points};

// Emkey::Moopad::performNeoMarkov (0x6d4f20)
inline constexpr CurvePoint Moopad_performNeoMarkov_0_points[] = {{1.0f, 0.9f}, {2.0f, 0.6f}, {3.0f, 0.3f}, {4.0f, 0.1f}};
inline constexpr Curve Moopad_performNeoMarkov_0{Moopad_performNeoMarkov_0_points};

// Emkey::Moopad::performNeoMarkov (0x6d4f20)
inline constexpr CurvePoint Moopad_performNeoMarkov_1_points[] = {{0.2f, 2.5f}, {0.5f, 1.5f}, {0.7f, 1.0f}, {1.5f, 0.6f}, {2.5f, 0.3f}, {4.0f, 0.1f}};
inline constexpr Curve Moopad_performNeoMarkov_1{Moopad_performNeoMarkov_1_points};

// Emkey::Mootouch::isSimpleTap (0x949130)
inline constexpr CurvePoint Mootouch_isSimpleTap_points[] = {{0.07f, 1.0f}, {0.1f, 0.5f}, {0.15f, 0.3f}, {0.2f, 0.1f}};
inline constexpr Curve Mootouch_isSimpleTap{Mootouch_isSimpleTap_points};

// Emkey::Mootouch::isProbablyProtractedSpaceTap (0x954e2c)
inline constexpr CurvePoint Mootouch_isProbablyProtractedSpaceTap_points[] = {{0.1f, 0.0f}, {0.4f, 0.1f}};
inline constexpr Curve Mootouch_isProbablyProtractedSpaceTap{Mootouch_isProbablyProtractedSpaceTap_points};

// Emkey::Mootouch::finalizeSlownessDetection (0x95fce8)
inline constexpr CurvePoint Mootouch_finalizeSlownessDetection_0_points[] = {{0.2f, -4.0f}, {0.4f, 0.2f}, {0.6f, 0.6f}, {0.76f, 1.0f}};
inline constexpr Curve Mootouch_finalizeSlownessDetection_0{Mootouch_finalizeSlownessDetection_0_points};

// Emkey::Mootouch::finalizeSlownessDetection (0x95fce8)
inline constexpr CurvePoint Mootouch_finalizeSlownessDetection_1_points[] = {{0.6f, 2.0f}, {1.0f, 1.0f}, {1.2f, 0.3f}, {1.6f, 0.2f}};
inline constexpr Curve Mootouch_finalizeSlownessDetection_1{Mootouch_finalizeSlownessDetection_1_points};

// Emkey::Mootouch::finalizeSlownessDetection (0x95fce8)
inline constexpr CurvePoint Mootouch_finalizeSlownessDetection_2_points[] = {{0.03f, 2.0f}, {0.05f, 1.0f}, {0.1f, 0.5f}, {0.15f, 0.3f}, {0.2f, 0.15f}, {0.35f, -0.5f}};
inline constexpr Curve Mootouch_finalizeSlownessDetection_2{Mootouch_finalizeSlownessDetection_2_points};

// Emkey::Mootouch::syncDampeningState (0x9623f0)
inline constexpr CurvePoint Mootouch_syncDampeningState_0_points[] = {{0.4f, 0.0f}, {1.0f, 0.3f}, {1.2f, 0.8f}, {1.34f, 1.0f}};
inline constexpr Curve Mootouch_syncDampeningState_0{Mootouch_syncDampeningState_0_points};

// Emkey::Mootouch::syncDampeningState (0x9623f0)
inline constexpr CurvePoint Mootouch_syncDampeningState_1_points[] = {{0.01f, 0.0f}, {0.05f, 0.2f}, {0.08f, 0.8f}, {0.1f, 1.0f}};
inline constexpr Curve Mootouch_syncDampeningState_1{Mootouch_syncDampeningState_1_points};

// Emkey::Mootouch::syncDampeningState (0x9623f0)
inline constexpr CurvePoint Mootouch_syncDampeningState_2_points[] = {{0.02f, 0.05f}, {0.04f, 0.2f}, {0.08f, 0.5f}, {0.12f, 0.75f}, {0.15f, 1.0f}};
inline constexpr Curve Mootouch_syncDampeningState_2{Mootouch_syncDampeningState_2_points};

// Emkey::Mootouch::syncDampeningState (0x9623f0)
inline constexpr CurvePoint Mootouch_syncDampeningState_3_points[] = {{-1.0f, 0.5f}, {-0.5f, 0.7f}, {0.0f, 1.0f}, {0.33f, 1.1f}, {0.66f, 1.5f}, {1.0f, 6.0f}};
inline constexpr Curve Mootouch_syncDampeningState_3{Mootouch_syncDampeningState_3_points};

// Emkey::Mootouch::syncDampeningState (0x9623f0)
inline constexpr CurvePoint Mootouch_syncDampeningState_4_points[] = {{0.0f, 1.0f}, {0.02f, 0.98f}, {0.04f, 0.96f}, {0.07f, 0.67f}, {0.1f, 0.4f}, {0.2f, 0.1f}, {0.3f, 0.0f}};
inline constexpr Curve Mootouch_syncDampeningState_4{Mootouch_syncDampeningState_4_points};

// Emkey::Mootouch::syncDampeningState (0x9623f0)
inline constexpr CurvePoint Mootouch_syncDampeningState_5_points[] = {{0.0f, 1.0f}, {0.5f, 0.95f}, {1.0f, 0.85f}, {1.15f, 0.5f}, {1.5f, 0.15f}, {1.75f, 0.0f}};
inline constexpr Curve Mootouch_syncDampeningState_5{Mootouch_syncDampeningState_5_points};

// Emkey::Mootouch::syncDampeningState (0x9623f0)
inline constexpr CurvePoint Mootouch_syncDampeningState_6_points[] = {{0.0f, 0.4f}, {0.5f, 0.75f}, {1.0f, 0.89f}, {1.3f, 0.96f}};
inline constexpr Curve Mootouch_syncDampeningState_6{Mootouch_syncDampeningState_6_points};

// Emkey::Mootouch::syncDampeningState (0x9623f0)
inline constexpr CurvePoint Mootouch_syncDampeningState_7_points[] = {{0.02f, 1.9f}, {0.04f, 1.3f}, {0.055f, 1.0f}, {0.07f, 0.8f}, {0.1f, 0.5f}, {0.13f, 0.25f}, {0.15f, 0.01f}};
inline constexpr Curve Mootouch_syncDampeningState_7{Mootouch_syncDampeningState_7_points};

// Emkey::Mootouch::syncDampeningState (0x9623f0)
inline constexpr CurvePoint Mootouch_syncDampeningState_8_points[] = {{0.06f, 7.0f}, {0.08f, 3.0f}, {0.1f, 1.0f}, {0.3f, 0.5f}};
inline constexpr Curve Mootouch_syncDampeningState_8{Mootouch_syncDampeningState_8_points};

// Emkey::PathSearch::resetEx (0x7c69e4)
inline constexpr CurvePoint PathSearch_resetEx_points[] = {{0.0f, 0.0f}, {1.4f, 0.4f}, {4.0f, 0.6f}, {10.0f, 0.8f}, {15.0f, 1.0f}};
inline constexpr Curve PathSearch_resetEx{PathSearch_resetEx_points};

// Emkey::PathSearch::gatherRoughEstimatedPlanarCoverages (0x7c9c9c)
inline constexpr CurvePoint PathSearch_gatherRoughEstimatedPlanarCoverages_0_points[] = {{1.0f, 0.8f}, {2.0f, 0.6f}, {3.0f, 0.5f}, {4.0f, 0.4f}};
inline constexpr Curve PathSearch_gatherRoughEstimatedPlanarCoverages_0{PathSearch_gatherRoughEstimatedPlanarCoverages_0_points};

// Emkey::PathSearch::gatherRoughEstimatedPlanarCoverages (0x7c9c9c)
inline constexpr CurvePoint PathSearch_gatherRoughEstimatedPlanarCoverages_1_points[] = {{0.0f, 1.0f}, {1.0f, 0.6f}, {2.0f, 0.1f}, {3.0f, 0.0f}};
inline constexpr Curve PathSearch_gatherRoughEstimatedPlanarCoverages_1{PathSearch_gatherRoughEstimatedPlanarCoverages_1_points};

// Emkey::PathSearch::syncStepAllowances (0x7ca48c)
inline constexpr CurvePoint PathSearch_syncStepAllowances_points[] = {{3.0f, 1.0f}, {4.0f, 0.5f}, {5.0f, 0.15f}, {6.0f, 0.0f}};
inline constexpr Curve PathSearch_syncStepAllowances{PathSearch_syncStepAllowances_points};

// Emkey::PathSearch::syncDoubleLetterAllowances (0x7cddf8)
inline constexpr CurvePoint PathSearch_syncDoubleLetterAllowances_points[] = {{0.05f, 0.0f}, {0.15f, 1.0f}};
inline constexpr Curve PathSearch_syncDoubleLetterAllowances{PathSearch_syncDoubleLetterAllowances_points};

// Emkey::PathSearch::syncGenericForelookAllowances (0x7ce9c8)
inline constexpr CurvePoint PathSearch_syncGenericForelookAllowances_points[] = {{0.0f, 0.5f}, {0.05f, 0.2f}, {0.1f, 0.1f}, {0.2f, 0.05f}, {0.3f, 0.0f}};
inline constexpr Curve PathSearch_syncGenericForelookAllowances{PathSearch_syncGenericForelookAllowances_points};

// Emkey::PathSearch::syncWordMultness (0x7d0b8c)
inline constexpr CurvePoint PathSearch_syncWordMultness_points[] = {{1.0f, 1.0f}, {2.0f, 1.0f}, {3.0f, 0.96f}, {4.0f, 0.9f}, {5.0f, 0.85f}, {6.0f, 0.8f}, {7.0f, 0.7f}, {10.0f, 0.6f}, {15.0f, 0.4f}};
inline constexpr Curve PathSearch_syncWordMultness{PathSearch_syncWordMultness_points};

// Emkey::PathSearch::considerAddingNextStep (0x7d0fc4)
inline constexpr CurvePoint PathSearch_considerAddingNextStep_0_points[] = {{0.0f, 0.5f}, {0.3f, 0.85f}, {1.0f, 1.0f}, {2.0f, 0.6f}, {3.0f, 0.3f}, {4.0f, 0.1f}};
inline constexpr Curve PathSearch_considerAddingNextStep_0{PathSearch_considerAddingNextStep_0_points};

// Emkey::PathSearch::considerAddingNextStep (0x7d0fc4)
inline constexpr CurvePoint PathSearch_considerAddingNextStep_1_points[] = {{-3.0f, 0.2f}, {-2.0f, 0.6f}, {-1.0f, 0.85f}, {0.0f, 0.9f}, {1.0f, 1.0f}, {2.0f, 0.85f}, {3.0f, 0.7f}, {4.0f, 0.4f}, {5.0f, 0.1f}};
inline constexpr Curve PathSearch_considerAddingNextStep_1{PathSearch_considerAddingNextStep_1_points};

// Emkey::PathSearch::gatherDirectionalCoverageForTouchPoint (0x7d3548)
inline constexpr CurvePoint PathSearch_gatherDirectionalCoverageForTouchPoint_0_points[] = {{1.0f, 90.0f}, {2.0f, 60.0f}, {3.0f, 45.0f}, {4.0f, 35.0f}};
inline constexpr Curve PathSearch_gatherDirectionalCoverageForTouchPoint_0{PathSearch_gatherDirectionalCoverageForTouchPoint_0_points};

// Emkey::PathSearch::gatherDirectionalCoverageForTouchPoint (0x7d3548)
inline constexpr CurvePoint PathSearch_gatherDirectionalCoverageForTouchPoint_1_points[] = {{-0.1f, 0.0f}, {0.0f, 0.4f}, {1.0f, 1.0f}, {2.0f, 0.2f}, {2.5f, 0.0f}};
inline constexpr Curve PathSearch_gatherDirectionalCoverageForTouchPoint_1{PathSearch_gatherDirectionalCoverageForTouchPoint_1_points};

// Emkey::PathSearch::gatherDirectionalCoverageForTouchPoint (0x7d3548)
inline constexpr CurvePoint PathSearch_gatherDirectionalCoverageForTouchPoint_2_points[] = {{-1.0f, 0.0f}, {0.0f, 0.6f}, {1.0f, 1.0f}, {2.0f, 0.2f}, {2.5f, 0.0f}};
inline constexpr Curve PathSearch_gatherDirectionalCoverageForTouchPoint_2{PathSearch_gatherDirectionalCoverageForTouchPoint_2_points};

// Emkey::PathSearch::gatherDirectionalCoverageForTouchPoint (0x7d3548)
inline constexpr CurvePoint PathSearch_gatherDirectionalCoverageForTouchPoint_3_points[] = {{-0.4f, 0.0f}, {-0.2f, 0.4f}, {0.0f, 1.0f}};
inline constexpr Curve PathSearch_gatherDirectionalCoverageForTouchPoint_3{PathSearch_gatherDirectionalCoverageForTouchPoint_3_points};

// Emkey::PathSearch::gatherEnderPlanarCoverage (0x7d6474)
inline constexpr CurvePoint PathSearch_gatherEnderPlanarCoverage_0_points[] = {{0.2f, 0.7f}, {0.6f, 1.0f}, {1.0f, 1.0f}, {2.0f, 1.0f}, {3.0f, 0.8f}, {4.0f, 0.5f}, {4.9f, 0.0f}};
inline constexpr Curve PathSearch_gatherEnderPlanarCoverage_0{PathSearch_gatherEnderPlanarCoverage_0_points};

// Emkey::PathSearch::gatherEnderPlanarCoverage (0x7d6474)
inline constexpr CurvePoint PathSearch_gatherEnderPlanarCoverage_1_points[] = {{-0.2f, 0.0f}, {0.0f, 0.9f}, {0.2f, 0.9f}, {1.0f, 1.0f}, {2.0f, 0.5f}, {3.3f, 0.0f}};
inline constexpr Curve PathSearch_gatherEnderPlanarCoverage_1{PathSearch_gatherEnderPlanarCoverage_1_points};

// Emkey::PathSearch::gatherEnderPlanarCoverage (0x7d6474)
inline constexpr CurvePoint PathSearch_gatherEnderPlanarCoverage_2_points[] = {{-0.5f, 0.0f}, {0.0f, 1.0f}, {1.0f, 0.3f}, {1.5f, 0.0f}};
inline constexpr Curve PathSearch_gatherEnderPlanarCoverage_2{PathSearch_gatherEnderPlanarCoverage_2_points};

// Emkey::PathSearch::checkTrieNodeEnderLengthMult (0x7deba8)
inline constexpr CurvePoint PathSearch_checkTrieNodeEnderLengthMult_points[] = {{0.0f, 1.0f}, {1.0f, 0.7f}, {2.0f, 0.5f}, {3.0f, 0.3f}, {4.0f, 0.1f}};
inline constexpr Curve PathSearch_checkTrieNodeEnderLengthMult{PathSearch_checkTrieNodeEnderLengthMult_points};

// Emkey::PredPath::multForCharSkip (0x813f64)
inline constexpr CurvePoint PredPath_multForCharSkip_points[] = {{0.0f, 1.0f}, {0.1f, 0.85f}, {0.14285715f, 0.75f}, {0.16666667f, 0.6f}, {0.2f, 0.4f}, {0.33f, 0.2f}, {0.5f, 0.05f}, {0.6f, 0.0f}};
inline constexpr Curve PredPath_multForCharSkip{PredPath_multForCharSkip_points};

// Emkey::PredPath::calculateNotLongEnoughMultpen (0x814144)
inline constexpr CurvePoint PredPath_calculateNotLongEnoughMultpen_points[] = {{1.0f, 1.0f}, {2.0f, 0.93f}, {3.0f, 0.85f}, {3.5f, 0.5f}, {5.0f, 0.3f}, {10.0f, 0.1f}};
inline constexpr Curve PredPath_calculateNotLongEnoughMultpen{PredPath_calculateNotLongEnoughMultpen_points};

// Emkey::PredPath::syncBalancedNovisitMult (0x81465c)
inline constexpr CurvePoint PredPath_syncBalancedNovisitMult_0_points[] = {{50.0f, 1.0f}, {120.0f, 0.6f}};
inline constexpr Curve PredPath_syncBalancedNovisitMult_0{PredPath_syncBalancedNovisitMult_0_points};

// Emkey::PredPath::syncBalancedNovisitMult (0x81465c)
inline constexpr CurvePoint PredPath_syncBalancedNovisitMult_1_points[] = {{5.0f, 1.0f}, {8.0f, 0.5f}, {12.0f, 0.2f}};
inline constexpr Curve PredPath_syncBalancedNovisitMult_1{PredPath_syncBalancedNovisitMult_1_points};

// Emkey::PredPath::syncBalancedNovisitMult (0x81465c)
inline constexpr CurvePoint PredPath_syncBalancedNovisitMult_2_points[] = {{2.0f, 0.0f}, {4.0f, 0.5f}, {6.0f, 1.0f}};
inline constexpr Curve PredPath_syncBalancedNovisitMult_2{PredPath_syncBalancedNovisitMult_2_points};

// Emkey::PredPath::determineUnicodeCompatibilityScore (0x814c4c)
inline constexpr CurvePoint PredPath_determineUnicodeCompatibilityScore_points[] = {{0.0f, 1.0f}, {1.0f, 0.7f}, {2.0f, 0.4f}, {3.0f, 0.2f}};
inline constexpr Curve PredPath_determineUnicodeCompatibilityScore{PredPath_determineUnicodeCompatibilityScore_points};

// Emkey::PredPath::determinePPSCKScoreMult (0x815ec0)
inline constexpr CurvePoint PredPath_determinePPSCKScoreMult_points[] = {{600.0f, 1.0f}, {1000.0f, 0.5f}, {1400.0f, 0.1f}, {1900.0f, 0.0f}};
inline constexpr Curve PredPath_determinePPSCKScoreMult{PredPath_determinePPSCKScoreMult_points};

// Emkey::PredPath::maybeRecordSlideVSPenalty (0x81c074)
inline constexpr CurvePoint PredPath_maybeRecordSlideVSPenalty_0_points[] = {{0.4f, 0.1f}, {1.0f, 0.7f}, {1.5f, 1.0f}};
inline constexpr Curve PredPath_maybeRecordSlideVSPenalty_0{PredPath_maybeRecordSlideVSPenalty_0_points};

// Emkey::PredPath::maybeRecordSlideVSPenalty (0x81c074)
inline constexpr CurvePoint PredPath_maybeRecordSlideVSPenalty_1_points[] = {{0.25f, 35.0f}, {0.5f, 28.0f}, {1.0f, 16.0f}, {2.0f, 7.0f}, {3.0f, 4.0f}};
inline constexpr Curve PredPath_maybeRecordSlideVSPenalty_1{PredPath_maybeRecordSlideVSPenalty_1_points};

// Emkey::PredPath::maybeRecordSlideVSPenalty (0x81c074)
inline constexpr CurvePoint PredPath_maybeRecordSlideVSPenalty_2_points[] = {{0.25f, 0.1f}, {0.5f, 0.2f}, {1.0f, 0.5f}, {2.0f, 0.8f}, {3.0f, 1.0f}};
inline constexpr Curve PredPath_maybeRecordSlideVSPenalty_2{PredPath_maybeRecordSlideVSPenalty_2_points};

// Emkey::PredPath::getBackwardsVisitationLookback (0x81d950)
inline constexpr CurvePoint PredPath_getBackwardsVisitationLookback_0_points[] = {{70.0f, 0.13f}, {120.0f, 0.28f}};
inline constexpr Curve PredPath_getBackwardsVisitationLookback_0{PredPath_getBackwardsVisitationLookback_0_points};

// Emkey::PredPath::getBackwardsVisitationLookback (0x81d950)
inline constexpr CurvePoint PredPath_getBackwardsVisitationLookback_1_points[] = {{2.0f, 0.0f}, {5.0f, 1.0f}};
inline constexpr Curve PredPath_getBackwardsVisitationLookback_1{PredPath_getBackwardsVisitationLookback_1_points};

// Emkey::SuggestionsColl::calculateChainPredScore (0x13588bc)
inline constexpr CurvePoint SuggestionsColl_calculateChainPredScore_points[] = {{0.0f, 1.0f}, {1.0f, 1.3f}, {2.0f, 1.4f}, {6.0f, 1.6f}, {12.0f, 1.85f}, {22.0f, 2.1f}, {30.0f, 2.3f}, {100.0f, 2.7f}};
inline constexpr Curve SuggestionsColl_calculateChainPredScore{SuggestionsColl_calculateChainPredScore_points};

// Emkey::WordData::syncMultScoring (0x825e58)
inline constexpr CurvePoint WordData_syncMultScoring_points[] = {{0.0f, 0.5f}, {5000.0f, 0.55f}, {10000.0f, 0.6f}, {20000.0f, 0.65f}, {50000.0f, 0.7f}, {100000.0f, 0.75f}, {200000.0f, 0.8f}, {500000.0f, 0.85f}, {1000000.0f, 0.9f}, {2000000.0f, 0.95f}, {10000000.0f, 1.0f}};
inline constexpr Curve WordData_syncMultScoring{WordData_syncMultScoring_points};

// Emkey::WordData::syncExtraScore (0x8264f4)
inline constexpr CurvePoint WordData_syncExtraScore_points[] = {{5000.0f, 1.0f}, {10000.0f, 1.5f}, {20000.0f, 2.0f}, {50000.0f, 2.5f}, {100000.0f, 3.4f}, {200000.0f, 4.0f}, {500000.0f, 4.5f}, {1000000.0f, 5.0f}, {2000000.0f, 5.5f}, {10000000.0f, 6.0f}};
inline constexpr Curve WordData_syncExtraScore{WordData_syncExtraScore_points};

}  // namespace nin::tuning
