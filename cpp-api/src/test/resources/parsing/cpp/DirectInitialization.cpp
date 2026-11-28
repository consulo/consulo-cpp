FBox2f ABrickPawn::GetBallBounds() const
{
	const FVector2f Half(BallSize * 0.5f, BallSize * 0.5f);
	const FVector2f Min(PaddleX - PaddleWidth * 0.5f, PaddleY);
	FVector2f Point(Left + Column * (BrickWidth + BrickGap), Top);
	return FBox2f(BallPosition - Half, BallPosition + Half);
}
